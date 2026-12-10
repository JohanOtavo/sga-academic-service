package edu.sga.academic.domain;

import static edu.sga.academic.domain.AcademicFixture.capture;
import static org.assertj.core.api.Assertions.assertThat;

import edu.sga.academic.domain.AcademicException.Kind;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Reglas de matrícula, incluida la idempotencia que protege de reintentos por red. */
class EnrollmentServiceTest {
    private static final String KEY = "sga-test:request-0001";

    private AcademicFixture sga;
    private Period period;
    private Course course;

    @BeforeEach
    void setUp() {
        sga = new AcademicFixture();
        period = sga.periods.given("2026-1", "ACTIVO");
        sga.people.with(7L, "ACTIVO", "DOCENTE").with(29L, "ACTIVO", "ESTUDIANTE");
        course = sga.courses.given(period.id(), 7L, "MAT-1", 3, 2, "DISPONIBLE");
    }

    private EnrollmentService.Outcome enroll(long courseId, Object studentId, String key) {
        return sga.enrollmentService.enroll(courseId, studentId, key,
                IdempotencyKeys.requestHash("enrollment:create", Long.toString(courseId),
                        String.valueOf(studentId)));
    }

    @Test
    @DisplayName("matricula a un estudiante activo en un curso disponible")
    void enroll_casoFeliz() {
        EnrollmentService.Outcome outcome = enroll(course.id(), "29", KEY);

        assertThat(outcome.replayed()).isFalse();
        assertThat(outcome.enrollment().activa()).isTrue();
        assertThat(outcome.enrollment().studentPersonId()).isEqualTo(29L);
        assertThat(sga.courses.enrollmentLocks).isPositive();
        assertThat(sga.enrollments.studentLocks).contains(29L);
    }

    @Test
    @DisplayName("el curso debe estar disponible y en período activo")
    void enroll_cursoNoDisponible_conflicto() {
        Course borrador = sga.courses.given(period.id(), 7L, "FIS-1", 3, 10, "CREADO");
        Period planeado = sga.periods.given("2026-2", "PLANEADO");
        Course futuro = sga.courses.given(planeado.id(), 7L, "QUI-1", 3, 10, "DISPONIBLE");

        assertThat(capture(() -> enroll(borrador.id(), "29", KEY)).code()).isEqualTo("COURSE_NOT_AVAILABLE");
        assertThat(capture(() -> enroll(futuro.id(), "29", "sga-test:request-0002")).code())
                .isEqualTo("COURSE_NOT_AVAILABLE");
    }

    @Test
    @DisplayName("la persona debe ser un estudiante activo")
    void enroll_personaNoElegible_rechaza() {
        sga.people.with(30L, "INACTIVO", "ESTUDIANTE");

        assertThat(capture(() -> enroll(course.id(), "7", KEY)).code()).isEqualTo("STUDENT_NOT_ELIGIBLE");
        assertThat(capture(() -> enroll(course.id(), "30", "sga-test:request-0002")).kind())
                .isEqualTo(Kind.UNPROCESSABLE);
        assertThat(capture(() -> enroll(course.id(), "404", "sga-test:request-0003")).code())
                .isEqualTo("PERSON_NOT_FOUND");
    }

    @Test
    @DisplayName("no se puede matricular dos veces en el mismo curso")
    void enroll_repetido_conflicto() {
        enroll(course.id(), "29", KEY);

        assertThat(capture(() -> enroll(course.id(), "29", "sga-test:request-0002")).code())
                .isEqualTo("ENROLLMENT_EXISTS");
    }

    @Test
    @DisplayName("tras cancelar, el estudiante puede volver a matricularse")
    void enroll_despuesDeCancelar_permitido() {
        EnrollmentService.Outcome first = enroll(course.id(), "29", KEY);
        sga.enrollmentService.cancel(first.enrollment().id(), "sga-test:cancel-0001",
                IdempotencyKeys.requestHash("enrollment:cancel", Long.toString(first.enrollment().id())));

        assertThat(enroll(course.id(), "29", "sga-test:request-0002").enrollment().activa()).isTrue();
    }

    @Test
    @DisplayName("el curso lleno no admite más matrículas")
    void enroll_cursoLleno_conflicto() {
        sga.people.with(30L, "ACTIVO", "ESTUDIANTE").with(31L, "ACTIVO", "ESTUDIANTE");
        enroll(course.id(), "29", "sga-test:request-0001");
        enroll(course.id(), "30", "sga-test:request-0002");

        assertThat(capture(() -> enroll(course.id(), "31", "sga-test:request-0003")).code())
                .isEqualTo("COURSE_FULL");
    }

    @Test
    @DisplayName("el estudiante no pasa de siete cursos en el mismo período")
    void enroll_limitePorPeriodo_conflicto() {
        for (int index = 0; index < EnrollmentService.MAX_COURSES_PER_PERIOD; index++) {
            Course extra = sga.courses.given(period.id(), 7L, "CUR-" + index, 3, 10, "DISPONIBLE");
            enroll(extra.id(), "29", "sga-test:request-100" + index);
        }
        Course octavo = sga.courses.given(period.id(), 7L, "CUR-8", 3, 10, "DISPONIBLE");

        assertThat(capture(() -> enroll(octavo.id(), "29", "sga-test:request-2000")).code())
                .isEqualTo("STUDENT_COURSE_LIMIT");
        assertThat(EnrollmentService.MAX_COURSES_PER_PERIOD).isEqualTo(7);
    }

    @Test
    @DisplayName("el límite de siete cursos se cuenta por período, no en total")
    void enroll_limiteEsPorPeriodo() {
        for (int index = 0; index < EnrollmentService.MAX_COURSES_PER_PERIOD; index++) {
            Course extra = sga.courses.given(period.id(), 7L, "CUR-" + index, 3, 10, "DISPONIBLE");
            enroll(extra.id(), "29", "sga-test:request-100" + index);
        }
        sga.periods.updateStatus(period.id(), "CERRADO");
        Period siguiente = sga.periods.given("2026-2", "ACTIVO");
        Course nuevo = sga.courses.given(siguiente.id(), 7L, "NUE-1", 3, 10, "DISPONIBLE");

        assertThat(enroll(nuevo.id(), "29", "sga-test:request-3000").enrollment().activa()).isTrue();
    }

    @Test
    @DisplayName("repetir la clave de idempotencia con los mismos datos devuelve la respuesta guardada")
    void enroll_mismaClave_reproduceLaRespuesta() {
        EnrollmentService.Outcome first = enroll(course.id(), "29", KEY);
        Map<String, Object> body = Map.of("enrollmentId", Long.toString(first.enrollment().id()),
                "courseId", Long.toString(course.id()), "studentPersonId", "29", "status", "ACTIVA",
                "enrolledAt", "2026-01-15T10:00Z", "cancelledAt", "");
        sga.enrollmentService.remember("enrollment:create", KEY,
                IdempotencyKeys.requestHash("enrollment:create", Long.toString(course.id()), "29"), 201, body);

        EnrollmentService.Outcome replay = enroll(course.id(), "29", KEY);

        assertThat(replay.replayed()).isTrue();
        assertThat(replay.replayedBody()).containsEntry("enrollmentId", Long.toString(first.enrollment().id()));
        assertThat(sga.enrollments.byCourse(course.id())).hasSize(1);
    }

    @Test
    @DisplayName("la misma clave con otros datos produce conflicto")
    void enroll_claveReutilizada_conflicto() {
        sga.people.with(30L, "ACTIVO", "ESTUDIANTE");
        enroll(course.id(), "29", KEY);
        sga.enrollmentService.remember("enrollment:create", KEY,
                IdempotencyKeys.requestHash("enrollment:create", Long.toString(course.id()), "29"), 201,
                Map.of("enrollmentId", "1"));

        assertThat(capture(() -> enroll(course.id(), "30", KEY)).code()).isEqualTo("IDEMPOTENCY_KEY_REUSED");
    }

    @Test
    @DisplayName("una clave de idempotencia ausente o mal formada se rechaza")
    void enroll_claveInvalida_rechaza() {
        assertThat(capture(() -> enroll(course.id(), "29", null)).code()).isEqualTo("IDEMPOTENCY_KEY_REQUIRED");
        assertThat(capture(() -> enroll(course.id(), "29", "corta")).code()).isEqualTo("IDEMPOTENCY_KEY_REQUIRED");
        assertThat(capture(() -> enroll(course.id(), "29", "con espacios aqui")).code())
                .isEqualTo("IDEMPOTENCY_KEY_REQUIRED");
    }

    @Test
    @DisplayName("un identificador de estudiante que no es un número positivo se rechaza")
    void enroll_estudianteInvalido_rechaza() {
        assertThat(capture(() -> enroll(course.id(), "abc", KEY)).code()).isEqualTo("VALIDATION_ERROR");
        assertThat(capture(() -> enroll(course.id(), "0", KEY)).code()).isEqualTo("VALIDATION_ERROR");
        assertThat(capture(() -> enroll(course.id(), null, KEY)).code()).isEqualTo("VALIDATION_ERROR");
    }

    @Test
    @DisplayName("cancelar una matrícula activa la deja cancelada y libera el cupo")
    void cancel_liberaElCupo() {
        long enrollmentId = enroll(course.id(), "29", KEY).enrollment().id();

        EnrollmentService.Outcome outcome = sga.enrollmentService.cancel(enrollmentId, "sga-test:cancel-0001",
                IdempotencyKeys.requestHash("enrollment:cancel", Long.toString(enrollmentId)));

        assertThat(outcome.enrollment().status()).isEqualTo("CANCELADA");
        assertThat(outcome.enrollment().cancelledAt()).isNotNull();
        assertThat(sga.enrollments.countActiveOf(course.id())).isZero();
    }

    @Test
    @DisplayName("cancelar dos veces produce conflicto, y una matrícula inexistente NOT_FOUND")
    void cancel_casosLimite() {
        long enrollmentId = enroll(course.id(), "29", KEY).enrollment().id();
        String hash = IdempotencyKeys.requestHash("enrollment:cancel", Long.toString(enrollmentId));
        sga.enrollmentService.cancel(enrollmentId, "sga-test:cancel-0001", hash);

        assertThat(capture(() -> sga.enrollmentService.cancel(enrollmentId, "sga-test:cancel-0002", hash)).code())
                .isEqualTo("ENROLLMENT_ALREADY_CANCELLED");
        assertThat(capture(() -> sga.enrollmentService.cancel(404L, "sga-test:cancel-0003",
                IdempotencyKeys.requestHash("enrollment:cancel", "404"))).code())
                .isEqualTo("ENROLLMENT_NOT_FOUND");
    }

    @Test
    @DisplayName("el listado de matrículas exige que el curso exista")
    void ofCourse_cursoInexistente_noEncontrado() {
        enroll(course.id(), "29", KEY);

        assertThat(sga.enrollmentService.ofCourse(course.id())).hasSize(1);
        assertThat(capture(() -> sga.enrollmentService.ofCourse(404L)).code()).isEqualTo("COURSE_NOT_FOUND");
    }
}
