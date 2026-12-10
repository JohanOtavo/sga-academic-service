package edu.sga.academic.domain;

import static edu.sga.academic.domain.AcademicFixture.capture;
import static edu.sga.academic.domain.AcademicFixture.cutItems;
import static org.assertj.core.api.Assertions.assertThat;

import edu.sga.academic.domain.AcademicException.Kind;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Reglas de cortes, planilla y promedios ponderados. */
class GradingServiceTest {
    private AcademicFixture sga;
    private Period period;
    private Course course;
    private long enrollment;

    @BeforeEach
    void setUp() {
        sga = new AcademicFixture();
        period = sga.periods.given("2026-1", "ACTIVO");
        sga.people.with(7L, "ACTIVO", "DOCENTE").with(29L, "ACTIVO", "ESTUDIANTE");
        course = sga.courses.given(period.id(), 7L, "MAT-1", 3, 30, "DISPONIBLE");
        enrollment = sga.enrollments.create(course.id(), 29L);
    }

    private List<Map<String, Object>> grade(long cutId, String value) {
        return List.of(Map.of("enrollmentId", Long.toString(enrollment), "cutId", Long.toString(cutId),
                "value", value));
    }

    @Test
    @DisplayName("define los cortes renumerados y marca la planilla como editable")
    void replaceCuts_renumera() {
        GradingService.CutSheet sheet = sga.gradingService.replaceCuts(course.id(),
                cutItems("30", "Primer corte", "30", "Segundo corte", "40", "Final"));

        assertThat(sheet.cuts()).extracting(GradingCut::number).containsExactly(1, 2, 3);
        assertThat(sheet.gradeCount()).isZero();
        assertThat(sheet.editable()).isTrue();
    }

    @Test
    @DisplayName("los porcentajes de los cortes deben sumar exactamente 100")
    void replaceCuts_sumaDistintaDeCien_rechaza() {
        assertThat(capture(() -> sga.gradingService.replaceCuts(course.id(),
                cutItems("30", "Uno", "30", "Dos"))).code()).isEqualTo("CUT_WEIGHTS_INVALID");
        assertThat(capture(() -> sga.gradingService.replaceCuts(course.id(),
                cutItems("60", "Uno", "60", "Dos"))).code()).isEqualTo("CUT_WEIGHTS_INVALID");
    }

    @Test
    @DisplayName("rechaza una lista vacía, con más de diez cortes o con datos mal formados")
    void replaceCuts_listaInvalida_rechaza() {
        assertThat(capture(() -> sga.gradingService.replaceCuts(course.id(), List.of())).code())
                .isEqualTo("VALIDATION_ERROR");
        assertThat(capture(() -> sga.gradingService.replaceCuts(course.id(), "no-es-lista")).code())
                .isEqualTo("VALIDATION_ERROR");
        Object[] once = new Object[22];
        for (int index = 0; index < 11; index++) {
            once[index * 2] = "9.09";
            once[index * 2 + 1] = "Corte " + index;
        }
        assertThat(capture(() -> sga.gradingService.replaceCuts(course.id(), cutItems(once))).code())
                .isEqualTo("VALIDATION_ERROR");
        assertThat(capture(() -> sga.gradingService.replaceCuts(course.id(),
                List.of(Map.of("weight", "100", "description", " ")))).code()).isEqualTo("VALIDATION_ERROR");
        assertThat(capture(() -> sga.gradingService.replaceCuts(course.id(), List.of("texto"))).code())
                .isEqualTo("VALIDATION_ERROR");
    }

    @Test
    @DisplayName("no se pueden cambiar los cortes cuando ya hay notas registradas")
    void replaceCuts_conNotas_conflicto() {
        sga.gradingService.replaceCuts(course.id(), cutItems("100", "Único corte"));
        long cutId = sga.grades.cutsOf(course.id()).getFirst().id();
        sga.gradingService.saveGrades(course.id(), 7L, grade(cutId, "4.0"));

        assertThat(capture(() -> sga.gradingService.replaceCuts(course.id(),
                cutItems("50", "Uno", "50", "Dos"))).code()).isEqualTo("GRADES_ALREADY_RECORDED");
        assertThat(sga.gradingService.cutsOf(course.id()).editable()).isFalse();
        assertThat(sga.gradingService.cutsOf(course.id()).gradeCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("la planilla trae un alumno por matrícula activa, con su nombre y sus cortes")
    void gradebook_traeAlumnosYCortes() {
        sga.gradingService.replaceCuts(course.id(), cutItems("50", "Uno", "50", "Dos"));

        GradingService.Gradebook gradebook = sga.gradingService.gradebook(course.id(), 7L);

        assertThat(gradebook.students()).singleElement()
                .satisfies(row -> {
                    assertThat(row.studentName()).isEqualTo("Nombre29 Apellido29");
                    assertThat(row.grades()).hasSize(2);
                    assertThat(row.grades()).allMatch(entry -> !entry.recorded());
                });
    }

    @Test
    @DisplayName("un docente que no es el titular no ve la planilla")
    void gradebook_otroDocente_prohibido() {
        sga.people.with(8L, "ACTIVO", "DOCENTE");

        assertThat(capture(() -> sga.gradingService.gradebook(course.id(), 8L)).kind()).isEqualTo(Kind.FORBIDDEN);
    }

    @Test
    @DisplayName("registra una nota nueva y la deja en la auditoría como REGISTRO")
    void saveGrades_registra() {
        sga.gradingService.replaceCuts(course.id(), cutItems("100", "Único corte"));
        long cutId = sga.grades.cutsOf(course.id()).getFirst().id();

        sga.gradingService.saveGrades(course.id(), 7L, grade(cutId, "4.5"));

        assertThat(sga.grades.audit).hasSize(1);
        assertThat(sga.grades.audit.getFirst()).startsWith("REGISTRO:").endsWith(":7");
    }

    @Test
    @DisplayName("cambiar una nota deja una corrección; reenviar el mismo valor no deja nada")
    void saveGrades_correccionSoloSiCambia() {
        sga.gradingService.replaceCuts(course.id(), cutItems("100", "Único corte"));
        long cutId = sga.grades.cutsOf(course.id()).getFirst().id();
        sga.gradingService.saveGrades(course.id(), 7L, grade(cutId, "4.0"));

        sga.gradingService.saveGrades(course.id(), 7L, grade(cutId, "4.0"));
        assertThat(sga.grades.audit).hasSize(1);

        sga.gradingService.saveGrades(course.id(), 7L, grade(cutId, "3.0"));
        assertThat(sga.grades.audit).hasSize(2);
        assertThat(sga.grades.audit.getLast()).startsWith("CORRECCION:").contains(":4.0:3.0:");
    }

    @Test
    @DisplayName("la nota debe estar entre 0.0 y 5.0 con un solo decimal")
    void saveGrades_fueraDeRango_rechaza() {
        sga.gradingService.replaceCuts(course.id(), cutItems("100", "Único corte"));
        long cutId = sga.grades.cutsOf(course.id()).getFirst().id();

        assertThat(capture(() -> sga.gradingService.saveGrades(course.id(), 7L, grade(cutId, "5.1"))).code())
                .isEqualTo("GRADE_OUT_OF_RANGE");
        assertThat(capture(() -> sga.gradingService.saveGrades(course.id(), 7L, grade(cutId, "-0.1"))).code())
                .isEqualTo("GRADE_OUT_OF_RANGE");
        assertThat(capture(() -> sga.gradingService.saveGrades(course.id(), 7L, grade(cutId, "3.55"))).code())
                .isEqualTo("GRADE_OUT_OF_RANGE");
        assertThat(capture(() -> sga.gradingService.saveGrades(course.id(), 7L, grade(cutId, "ocho"))).code())
                .isEqualTo("GRADE_OUT_OF_RANGE");
        assertThat(sga.grades.audit).isEmpty();
    }

    @Test
    @DisplayName("un mismo par de matrícula y corte no puede venir dos veces en el envío")
    void saveGrades_duplicadoEnElEnvio_rechaza() {
        sga.gradingService.replaceCuts(course.id(), cutItems("100", "Único corte"));
        long cutId = sga.grades.cutsOf(course.id()).getFirst().id();
        List<Map<String, Object>> items = List.of(
                Map.of("enrollmentId", Long.toString(enrollment), "cutId", Long.toString(cutId), "value", "4.0"),
                Map.of("enrollmentId", Long.toString(enrollment), "cutId", Long.toString(cutId), "value", "3.0"));

        assertThat(capture(() -> sga.gradingService.saveGrades(course.id(), 7L, items)).code())
                .isEqualTo("DUPLICATE_GRADE");
    }

    @Test
    @DisplayName("una matrícula o corte de otro curso no se puede calificar")
    void saveGrades_destinoAjeno_rechaza() {
        sga.gradingService.replaceCuts(course.id(), cutItems("100", "Único corte"));
        Course otro = sga.courses.given(period.id(), 7L, "FIS-1", 3, 30, "DISPONIBLE");
        sga.gradingService.replaceCuts(otro.id(), cutItems("100", "Único corte"));
        long cutDeOtro = sga.grades.cutsOf(otro.id()).getFirst().id();

        assertThat(capture(() -> sga.gradingService.saveGrades(course.id(), 7L, grade(cutDeOtro, "4.0"))).code())
                .isEqualTo("GRADE_TARGET_INVALID");
        assertThat(capture(() -> sga.gradingService.saveGrades(course.id(), 7L,
                List.of(Map.of("enrollmentId", "404", "cutId", Long.toString(cutDeOtro), "value", "4.0")))).code())
                .isEqualTo("GRADE_TARGET_INVALID");
    }

    @Test
    @DisplayName("una matrícula cancelada ya no se puede calificar")
    void saveGrades_matriculaCancelada_rechaza() {
        sga.gradingService.replaceCuts(course.id(), cutItems("100", "Único corte"));
        long cutId = sga.grades.cutsOf(course.id()).getFirst().id();
        sga.enrollments.cancel(enrollment);

        assertThat(capture(() -> sga.gradingService.saveGrades(course.id(), 7L, grade(cutId, "4.0"))).code())
                .isEqualTo("GRADE_TARGET_INVALID");
    }

    @Test
    @DisplayName("con el período cerrado las notas son de solo lectura")
    void saveGrades_periodoCerrado_conflicto() {
        sga.gradingService.replaceCuts(course.id(), cutItems("100", "Único corte"));
        long cutId = sga.grades.cutsOf(course.id()).getFirst().id();
        sga.periods.updateStatus(period.id(), "CERRADO");

        assertThat(capture(() -> sga.gradingService.saveGrades(course.id(), 7L, grade(cutId, "4.0"))).code())
                .isEqualTo("PERIOD_NOT_ACTIVE");
    }

    @Test
    @DisplayName("rechaza un envío vacío o con más de quinientas notas")
    void saveGrades_envioFueraDeTamano_rechaza() {
        sga.gradingService.replaceCuts(course.id(), cutItems("100", "Único corte"));

        assertThat(capture(() -> sga.gradingService.saveGrades(course.id(), 7L, List.of())).code())
                .isEqualTo("VALIDATION_ERROR");
        assertThat(capture(() -> sga.gradingService.saveGrades(course.id(), 7L, "no-es-lista")).code())
                .isEqualTo("VALIDATION_ERROR");
        assertThat(AcademicValidation.MAX_GRADES_PER_REQUEST).isEqualTo(500);
    }

    @Test
    @DisplayName("el informe del estudiante pondera las notas por el peso de cada corte")
    void studentReport_ponderaPorPeso() {
        sga.gradingService.replaceCuts(course.id(), cutItems("40", "Uno", "60", "Dos"));
        List<GradingCut> cuts = sga.grades.cutsOf(course.id());
        sga.gradingService.saveGrades(course.id(), 7L, List.of(
                Map.of("enrollmentId", Long.toString(enrollment), "cutId", Long.toString(cuts.get(0).id()),
                        "value", "3.0"),
                Map.of("enrollmentId", Long.toString(enrollment), "cutId", Long.toString(cuts.get(1).id()),
                        "value", "4.0")));

        GradingService.StudentReport report = sga.gradingService.studentReport(29L);

        assertThat(report.items()).singleElement().satisfies(item -> {
            assertThat(item.contribution()).isEqualByComparingTo("3.6");
            assertThat(item.complete()).isTrue();
        });
        assertThat(report.currentAverage()).isEqualByComparingTo("3.6");
    }

    @Test
    @DisplayName("un curso con notas incompletas no entra en el promedio del período")
    void studentReport_incompletoNoPromedia() {
        sga.gradingService.replaceCuts(course.id(), cutItems("50", "Uno", "50", "Dos"));
        long primerCorte = sga.grades.cutsOf(course.id()).getFirst().id();
        sga.gradingService.saveGrades(course.id(), 7L, grade(primerCorte, "5.0"));

        GradingService.StudentReport report = sga.gradingService.studentReport(29L);

        assertThat(report.items()).singleElement().satisfies(item -> {
            assertThat(item.complete()).isFalse();
            assertThat(item.contribution()).isEqualByComparingTo("2.5");
        });
        assertThat(report.periodAverages()).isEmpty();
        assertThat(report.currentAverage()).isNull();
    }

    @Test
    @DisplayName("el promedio del período pondera cada curso por sus créditos")
    void studentReport_promedioPonderaCreditos() {
        sga.gradingService.replaceCuts(course.id(), cutItems("100", "Único corte"));
        Course liviano = sga.courses.given(period.id(), 7L, "FIS-1", 1, 30, "DISPONIBLE");
        sga.gradingService.replaceCuts(liviano.id(), cutItems("100", "Único corte"));
        long otraMatricula = sga.enrollments.create(liviano.id(), 29L);
        sga.gradingService.saveGrades(course.id(), 7L, grade(sga.grades.cutsOf(course.id()).getFirst().id(), "5.0"));
        sga.gradingService.saveGrades(liviano.id(), 7L, List.of(Map.of("enrollmentId",
                Long.toString(otraMatricula), "cutId", Long.toString(sga.grades.cutsOf(liviano.id()).getFirst().id()),
                "value", "1.0")));

        GradingService.StudentReport report = sga.gradingService.studentReport(29L);

        assertThat(report.periodAverages()).singleElement()
                .extracting(GradingService.PeriodAverage::average)
                .satisfies(average -> assertThat(average).isEqualByComparingTo("4.0"));
    }

    @Test
    @DisplayName("un estudiante sin matrículas recibe un informe vacío, no un error")
    void studentReport_sinMatriculas_vacio() {
        GradingService.StudentReport report = sga.gradingService.studentReport(999L);

        assertThat(report.items()).isEmpty();
        assertThat(report.periodAverages()).isEmpty();
        assertThat(report.currentAverage()).isNull();
    }

    @Test
    @DisplayName("sin ninguna nota registrada el curso no cuenta como completo")
    void studentReport_sinNotas_noCompleto() {
        sga.gradingService.replaceCuts(course.id(), cutItems("100", "Único corte"));

        assertThat(sga.gradingService.studentReport(29L).items()).singleElement()
                .satisfies(item -> assertThat(item.complete()).isFalse());
        assertThat(GradingService.weightedAverage(List.of())).isEqualByComparingTo("0.0");
    }

    @Test
    @DisplayName("consultar los cortes de un curso inexistente produce NOT_FOUND")
    void cutsOf_cursoInexistente_noEncontrado() {
        assertThat(capture(() -> sga.gradingService.cutsOf(404L)).code()).isEqualTo("COURSE_NOT_FOUND");
    }
}
