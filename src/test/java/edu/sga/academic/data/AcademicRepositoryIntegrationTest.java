package edu.sga.academic.data;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import edu.sga.academic.domain.AcademicException;
import edu.sga.academic.domain.Course;
import edu.sga.academic.domain.CourseDraft;
import edu.sga.academic.domain.CutDraft;
import edu.sga.academic.domain.Enrollment;
import edu.sga.academic.domain.GradeEntry;
import edu.sga.academic.domain.GradingCut;
import edu.sga.academic.domain.IdempotencyStore;
import edu.sga.academic.domain.Period;
import edu.sga.academic.domain.PeriodDraft;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.postgresql.ds.PGSimpleDataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/**
 * Comprueba el SQL contra un PostgreSQL real con las migraciones aplicadas: los tipos que
 * devuelve el driver, las claves únicas y las consultas de cierre de período.
 */
@Testcontainers
class AcademicRepositoryIntegrationTest {
    @Container
    @SuppressWarnings("resource")
    private static final PostgreSQLContainer<?> POSTGRES =
            new PostgreSQLContainer<>("postgres:16-alpine").withDatabaseName("academic");

    private static JdbcTemplate jdbc;
    private JdbcPeriodRepository periods;
    private JdbcCourseRepository courses;
    private JdbcEnrollmentRepository enrollments;
    private JdbcGradingRepository grading;
    private JdbcIdempotencyStore idempotency;

    @BeforeAll
    static void migrate() {
        PGSimpleDataSource dataSource = new PGSimpleDataSource();
        dataSource.setUrl(POSTGRES.getJdbcUrl());
        dataSource.setUser(POSTGRES.getUsername());
        dataSource.setPassword(POSTGRES.getPassword());
        Flyway.configure().dataSource((DataSource) dataSource).load().migrate();
        jdbc = new JdbcTemplate(dataSource);
    }

    @BeforeEach
    void setUp() {
        periods = new JdbcPeriodRepository(jdbc);
        courses = new JdbcCourseRepository(jdbc);
        enrollments = new JdbcEnrollmentRepository(jdbc);
        grading = new JdbcGradingRepository(jdbc);
        idempotency = new JdbcIdempotencyStore(jdbc);
        jdbc.update("DELETE FROM idempotency_request");
        jdbc.update("DELETE FROM grade_audit");
        jdbc.update("DELETE FROM academic_grade");
        jdbc.update("DELETE FROM grading_cut");
        jdbc.update("DELETE FROM enrollment");
        jdbc.update("DELETE FROM academic_course");
        jdbc.update("DELETE FROM academic_period");
    }

    private long givenPeriod(String code, String status) {
        long id = periods.create(new PeriodDraft(code, "Período " + code, LocalDate.of(2026, 1, 15),
                LocalDate.of(2026, 6, 15)));
        periods.updateStatus(id, status);
        return id;
    }

    private long givenCourse(long periodId, String code, int capacity, String status) {
        long id = courses.create(new CourseDraft(periodId, 7L, code, "Curso " + code, 3, capacity));
        courses.updateStatus(id, status);
        return id;
    }

    @Test
    @DisplayName("el período se guarda y se lee con fechas de tipo LocalDate")
    void periodo_tiposDeFecha() {
        long id = givenPeriod("2026-1", "ACTIVO");

        Period stored = periods.findById(id).orElseThrow();

        assertThat(stored.startDate()).isEqualTo(LocalDate.of(2026, 1, 15));
        assertThat(stored.active()).isTrue();
        assertThat(periods.findById(999_999L)).isEmpty();
    }

    @Test
    @DisplayName("un código de período repetido produce conflicto, no un error interno")
    void periodo_codigoRepetido_conflicto() {
        givenPeriod("2026-1", "PLANEADO");

        assertThatThrownBy(() -> periods.create(new PeriodDraft("2026-1", "Otro", LocalDate.of(2026, 7, 1),
                LocalDate.of(2026, 12, 1))))
                .isInstanceOf(AcademicException.class)
                .extracting(error -> ((AcademicException) error).code()).isEqualTo("PERIOD_CODE_EXISTS");
    }

    @Test
    @DisplayName("el listado de períodos filtra por estado y acota el número de filas")
    void periodo_listadoFiltraYAcota() {
        givenPeriod("2026-1", "ACTIVO");
        givenPeriod("2026-2", "PLANEADO");
        givenPeriod("2026-3", "PLANEADO");

        assertThat(periods.listing(null, 200)).hasSize(3);
        assertThat(periods.listing("PLANEADO", 200)).hasSize(2);
        assertThat(periods.listing(null, 1)).hasSize(1);
        assertThat(periods.countOtherActive(999L)).isEqualTo(1);
    }

    @Test
    @DisplayName("actualizar un período inexistente devuelve falso y el cerrojo no falla")
    void periodo_actualizarInexistenteYCerrojo() {
        assertThat(periods.update(999_999L, new PeriodDraft("X", "X", LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 2, 1)))).isFalse();
        periods.lockPeriodInvariant();
    }

    @Test
    @DisplayName("el curso trae el período en el mismo registro y cuenta los matriculados")
    void curso_traePeriodoYMatriculados() {
        long periodId = givenPeriod("2026-1", "ACTIVO");
        long courseId = givenCourse(periodId, "MAT-1", 30, "DISPONIBLE");
        enrollments.create(courseId, 29L);
        long cancelada = enrollments.create(courseId, 30L);
        enrollments.cancel(cancelada);

        Course stored = courses.findById(courseId).orElseThrow();

        assertThat(stored.periodCode()).isEqualTo("2026-1");
        assertThat(stored.inActivePeriod()).isTrue();
        assertThat(stored.enrolled()).isEqualTo(1);
        assertThat(stored.createdAt()).isNotNull();
    }

    @Test
    @DisplayName("un código de curso repetido en el mismo período produce conflicto")
    void curso_codigoRepetido_conflicto() {
        long periodId = givenPeriod("2026-1", "ACTIVO");
        givenCourse(periodId, "MAT-1", 30, "CREADO");

        assertThatThrownBy(() -> courses.create(new CourseDraft(periodId, 7L, "MAT-1", "Otro", 3, 10)))
                .isInstanceOf(AcademicException.class)
                .extracting(error -> ((AcademicException) error).code()).isEqualTo("COURSE_CODE_EXISTS");
    }

    @Test
    @DisplayName("el mismo código sí se admite en otro período")
    void curso_mismoCodigoEnOtroPeriodo_permitido() {
        long primero = givenPeriod("2026-1", "ACTIVO");
        long segundo = givenPeriod("2026-2", "PLANEADO");
        givenCourse(primero, "MAT-1", 30, "CREADO");

        assertThat(courses.create(new CourseDraft(segundo, 7L, "MAT-1", "Cálculo", 3, 30))).isPositive();
    }

    @Test
    @DisplayName("el listado de cursos filtra por período, estado y texto")
    void curso_listadoFiltra() {
        long periodId = givenPeriod("2026-1", "ACTIVO");
        givenCourse(periodId, "MAT-1", 30, "DISPONIBLE");
        givenCourse(periodId, "FIS-1", 30, "CREADO");

        assertThat(courses.listing(null, null, null)).hasSize(2);
        assertThat(courses.listing(periodId, "DISPONIBLE", null)).hasSize(1);
        assertThat(courses.listing(periodId, null, "fis")).hasSize(1);
        assertThat(courses.taughtBy(7L)).hasSize(2);
        assertThat(courses.taughtBy(8L)).isEmpty();
        courses.lockForEnrollment(periodId);
    }

    @Test
    @DisplayName("la matrícula se lee con marcas de tiempo en ISO-8601")
    void matricula_marcasDeTiempo() {
        long periodId = givenPeriod("2026-1", "ACTIVO");
        long courseId = givenCourse(periodId, "MAT-1", 30, "DISPONIBLE");
        long id = enrollments.create(courseId, 29L);

        Enrollment stored = enrollments.findById(id).orElseThrow();

        assertThat(stored.enrolledAt()).isNotNull();
        assertThat(stored.enrolledAt().toString()).contains("T");
        assertThat(stored.cancelledAt()).isNull();
        assertThat(stored.activa()).isTrue();
        assertThat(enrollments.findByIdForUpdate(id)).isPresent();
        assertThat(enrollments.findById(999_999L)).isEmpty();
    }

    @Test
    @DisplayName("los contadores de matrícula distinguen activas, repetidas y por período")
    void matricula_contadores() {
        long periodId = givenPeriod("2026-1", "ACTIVO");
        long primero = givenCourse(periodId, "MAT-1", 30, "DISPONIBLE");
        long segundo = givenCourse(periodId, "FIS-1", 30, "DISPONIBLE");
        enrollments.create(primero, 29L);
        enrollments.create(segundo, 29L);
        long cancelada = enrollments.create(primero, 30L);
        enrollments.cancel(cancelada);

        assertThat(enrollments.countActiveOf(primero)).isEqualTo(1);
        assertThat(enrollments.countHistoryOf(primero)).isEqualTo(2);
        assertThat(enrollments.hasActiveEnrollment(primero, 29L)).isTrue();
        assertThat(enrollments.hasActiveEnrollment(primero, 30L)).isFalse();
        assertThat(enrollments.countActiveInPeriod(periodId, 29L)).isEqualTo(2);
        assertThat(enrollments.activeByCourse(primero)).hasSize(1);
        assertThat(enrollments.byCourse(primero)).hasSize(2);
        enrollments.lockStudent(29L);
    }

    @Test
    @DisplayName("los cortes se reemplazan por completo y se leen ordenados")
    void cortes_seReemplazan() {
        long periodId = givenPeriod("2026-1", "ACTIVO");
        long courseId = givenCourse(periodId, "MAT-1", 30, "DISPONIBLE");

        grading.replaceCuts(courseId, List.of(new CutDraft(1, new BigDecimal("30.00"), "Uno"),
                new CutDraft(2, new BigDecimal("70.00"), "Dos")));
        assertThat(grading.cutsOf(courseId)).extracting(GradingCut::number).containsExactly(1, 2);

        grading.replaceCuts(courseId, List.of(new CutDraft(1, new BigDecimal("100.00"), "Único")));
        assertThat(grading.cutsOf(courseId)).singleElement()
                .extracting(GradingCut::description).isEqualTo("Único");
        assertThat(grading.gradeCountOf(courseId)).isZero();
    }

    @Test
    @DisplayName("registrar y corregir una nota deja ambas entradas en la auditoría")
    void notas_registroYCorreccion() {
        long periodId = givenPeriod("2026-1", "ACTIVO");
        long courseId = givenCourse(periodId, "MAT-1", 30, "DISPONIBLE");
        long enrollmentId = enrollments.create(courseId, 29L);
        grading.replaceCuts(courseId, List.of(new CutDraft(1, new BigDecimal("100.00"), "Único")));
        long cutId = grading.cutsOf(courseId).getFirst().id();

        grading.insertGrade(enrollmentId, cutId, new BigDecimal("4.0"), 7L);
        assertThat(grading.gradeCountOf(courseId)).isEqualTo(1);
        var stored = grading.findForUpdate(enrollmentId, cutId).orElseThrow();
        assertThat(stored.value()).isEqualByComparingTo("4.0");

        grading.correctGrade(stored.id(), stored.value(), new BigDecimal("3.0"), 7L);
        Integer audits = jdbc.queryForObject("SELECT count(*) FROM grade_audit WHERE grade_id=?", Integer.class,
                stored.id());
        assertThat(audits).isEqualTo(2);
        assertThat(grading.findForUpdate(enrollmentId, cutId).orElseThrow().value()).isEqualByComparingTo("3.0");
    }

    @Test
    @DisplayName("las notas por matrícula incluyen los cortes aún sin calificar")
    void notas_incluyenPendientes() {
        long periodId = givenPeriod("2026-1", "ACTIVO");
        long courseId = givenCourse(periodId, "MAT-1", 30, "DISPONIBLE");
        long enrollmentId = enrollments.create(courseId, 29L);
        grading.replaceCuts(courseId, List.of(new CutDraft(1, new BigDecimal("50.00"), "Uno"),
                new CutDraft(2, new BigDecimal("50.00"), "Dos")));
        long cutId = grading.cutsOf(courseId).getFirst().id();
        grading.insertGrade(enrollmentId, cutId, new BigDecimal("4.0"), 7L);

        Map<Long, List<GradeEntry>> grades = grading.gradesOf(List.of(enrollmentId));

        assertThat(grades.get(enrollmentId)).hasSize(2);
        assertThat(grades.get(enrollmentId).get(0).recorded()).isTrue();
        assertThat(grades.get(enrollmentId).get(1).recorded()).isFalse();
        assertThat(grades.get(enrollmentId).get(1).status()).isEqualTo("PENDIENTE");
        assertThat(grading.gradesOf(List.of())).isEmpty();
    }

    @Test
    @DisplayName("el destino de una nota se valida contra el curso y el estado de la matrícula")
    void notas_destinoSeValida() {
        long periodId = givenPeriod("2026-1", "ACTIVO");
        long courseId = givenCourse(periodId, "MAT-1", 30, "DISPONIBLE");
        long otroCurso = givenCourse(periodId, "FIS-1", 30, "DISPONIBLE");
        long enrollmentId = enrollments.create(courseId, 29L);
        grading.replaceCuts(courseId, List.of(new CutDraft(1, new BigDecimal("100.00"), "Único")));
        grading.replaceCuts(otroCurso, List.of(new CutDraft(1, new BigDecimal("100.00"), "Único")));
        long cutId = grading.cutsOf(courseId).getFirst().id();
        long cutAjeno = grading.cutsOf(otroCurso).getFirst().id();

        assertThat(grading.targetBelongsToCourse(enrollmentId, courseId, cutId)).isTrue();
        assertThat(grading.targetBelongsToCourse(enrollmentId, courseId, cutAjeno)).isFalse();
        assertThat(grading.targetBelongsToCourse(enrollmentId, otroCurso, cutId)).isFalse();

        enrollments.cancel(enrollmentId);
        assertThat(grading.targetBelongsToCourse(enrollmentId, courseId, cutId)).isFalse();
    }

    @Test
    @DisplayName("el cierre de período detecta las matrículas con notas pendientes")
    void cierre_detectaPendientes() {
        long periodId = givenPeriod("2026-1", "ACTIVO");
        long courseId = givenCourse(periodId, "MAT-1", 30, "DISPONIBLE");
        long enrollmentId = enrollments.create(courseId, 29L);

        assertThat(enrollments.countIncompleteInPeriod(periodId)).isEqualTo(1);

        grading.replaceCuts(courseId, List.of(new CutDraft(1, new BigDecimal("40.00"), "Uno"),
                new CutDraft(2, new BigDecimal("60.00"), "Dos")));
        assertThat(enrollments.countIncompleteInPeriod(periodId)).isEqualTo(1);

        List<GradingCut> cuts = grading.cutsOf(courseId);
        grading.insertGrade(enrollmentId, cuts.get(0).id(), new BigDecimal("3.0"), 7L);
        assertThat(enrollments.countIncompleteInPeriod(periodId)).isEqualTo(1);

        grading.insertGrade(enrollmentId, cuts.get(1).id(), new BigDecimal("4.0"), 7L);
        assertThat(enrollments.countIncompleteInPeriod(periodId)).isZero();
    }

    @Test
    @DisplayName("al cerrar se calcula la nota definitiva ponderada y la aprobación")
    void cierre_calculaDefinitiva() {
        long periodId = givenPeriod("2026-1", "ACTIVO");
        long courseId = givenCourse(periodId, "MAT-1", 30, "DISPONIBLE");
        long aprobado = enrollments.create(courseId, 29L);
        long reprobado = enrollments.create(courseId, 30L);
        grading.replaceCuts(courseId, List.of(new CutDraft(1, new BigDecimal("40.00"), "Uno"),
                new CutDraft(2, new BigDecimal("60.00"), "Dos")));
        List<GradingCut> cuts = grading.cutsOf(courseId);
        grading.insertGrade(aprobado, cuts.get(0).id(), new BigDecimal("3.0"), 7L);
        grading.insertGrade(aprobado, cuts.get(1).id(), new BigDecimal("4.0"), 7L);
        grading.insertGrade(reprobado, cuts.get(0).id(), new BigDecimal("1.0"), 7L);
        grading.insertGrade(reprobado, cuts.get(1).id(), new BigDecimal("2.0"), 7L);

        enrollments.finalizeGradesOfPeriod(periodId);

        Enrollment primero = enrollments.findById(aprobado).orElseThrow();
        assertThat(primero.status()).isEqualTo("FINALIZADA");
        assertThat(primero.finalGrade()).isEqualByComparingTo("3.6");
        assertThat(primero.approved()).isTrue();
        assertThat(enrollments.findById(reprobado).orElseThrow().approved()).isFalse();
    }

    @Test
    @DisplayName("el informe del estudiante trae curso y período en el mismo registro")
    void informeDelEstudiante() {
        long periodId = givenPeriod("2026-1", "ACTIVO");
        long courseId = givenCourse(periodId, "MAT-1", 30, "DISPONIBLE");
        enrollments.create(courseId, 29L);

        assertThat(enrollments.byStudent(29L)).singleElement().satisfies(row -> {
            assertThat(row.courseCode()).isEqualTo("MAT-1");
            assertThat(row.periodCode()).isEqualTo("2026-1");
            assertThat(row.periodStatus()).isEqualTo("ACTIVO");
            assertThat(row.credits()).isEqualTo(3);
        });
        assertThat(enrollments.byStudent(999L)).isEmpty();
    }

    @Test
    @DisplayName("la respuesta idempotente se guarda y se recupera con su huella")
    void idempotencia_guardaYRecupera() {
        idempotency.lock("enrollment:create", "sga-test:request-0001");
        assertThat(idempotency.find("enrollment:create", "sga-test:request-0001")).isEmpty();

        idempotency.store("enrollment:create", "sga-test:request-0001", "huella-abc", 201,
                Map.of("enrollmentId", "11", "courseId", "5", "studentPersonId", "29", "status", "ACTIVA",
                        "enrolledAt", "2026-01-21T09:00Z", "cancelledAt", ""));

        IdempotencyStore.StoredResponse stored =
                idempotency.find("enrollment:create", "sga-test:request-0001").orElseThrow();
        assertThat(stored.requestHash()).isEqualTo("huella-abc");
        assertThat(stored.status()).isEqualTo(201);
        assertThat(stored.body()).containsEntry("enrollmentId", "11").containsEntry("status", "ACTIVA");
    }

    @Test
    @DisplayName("la misma clave en otra operación es un registro distinto")
    void idempotencia_claveePorOperacion() {
        idempotency.store("enrollment:create", "sga-test:misma-clave", "huella-a", 201,
                Map.of("enrollmentId", "11"));
        idempotency.store("enrollment:cancel", "sga-test:misma-clave", "huella-b", 200,
                Map.of("enrollmentId", "11"));

        assertThat(idempotency.find("enrollment:create", "sga-test:misma-clave").orElseThrow().requestHash())
                .isEqualTo("huella-a");
        assertThat(idempotency.find("enrollment:cancel", "sga-test:misma-clave").orElseThrow().status())
                .isEqualTo(200);
    }
}
