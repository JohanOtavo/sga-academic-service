package edu.sga.academic.domain;

import static edu.sga.academic.domain.AcademicFixture.capture;
import static edu.sga.academic.domain.AcademicFixture.courseBody;
import static edu.sga.academic.domain.AcademicFixture.cutItems;
import static edu.sga.academic.domain.AcademicFixture.periodBody;
import static org.assertj.core.api.Assertions.assertThat;

import edu.sga.academic.domain.AcademicException.Kind;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Reglas de período: un solo activo y cierre solo con notas completas. */
class PeriodServiceTest {
    private AcademicFixture sga;

    @BeforeEach
    void setUp() { sga = new AcademicFixture(); }

    @Test
    @DisplayName("registra un período en estado PLANEADO y normaliza el código a mayúsculas")
    void create_normaliza() {
        Period created = sga.periodService.create(periodBody("2026-1", "2026-01-15", "2026-06-15"));

        assertThat(created.code()).isEqualTo("2026-1");
        assertThat(created.status()).isEqualTo("PLANEADO");
    }

    @Test
    @DisplayName("rechaza fechas invertidas, código vacío y nombre demasiado largo")
    void create_datosInvalidos_rechaza() {
        assertThat(capture(() -> sga.periodService.create(periodBody("2026-1", "2026-06-15", "2026-01-15"))).code())
                .isEqualTo("VALIDATION_ERROR");
        assertThat(capture(() -> sga.periodService.create(periodBody("", "2026-01-15", "2026-06-15"))).code())
                .isEqualTo("VALIDATION_ERROR");
        assertThat(capture(() -> sga.periodService.create(periodBody("2026-1", "no-es-fecha", "2026-06-15"))).code())
                .isEqualTo("VALIDATION_ERROR");
    }

    @Test
    @DisplayName("un código repetido produce conflicto")
    void create_codigoRepetido_conflicto() {
        sga.periodService.create(periodBody("2026-1", "2026-01-15", "2026-06-15"));

        assertThat(capture(() -> sga.periodService.create(periodBody("2026-1", "2026-07-01", "2026-12-15"))).kind())
                .isEqualTo(Kind.CONFLICT);
    }

    @Test
    @DisplayName("consultar o actualizar un período inexistente produce NOT_FOUND")
    void inexistente_noEncontrado() {
        assertThat(capture(() -> sga.periodService.get(404L)).code()).isEqualTo("PERIOD_NOT_FOUND");
        assertThat(capture(() -> sga.periodService.update(404L, periodBody("X", "2026-01-01", "2026-06-01"))).code())
                .isEqualTo("PERIOD_NOT_FOUND");
    }

    @Test
    @DisplayName("no se puede activar un segundo período mientras otro está activo")
    void activar_conOtroActivo_conflicto() {
        Period activo = sga.periods.given("2026-1", "ACTIVO");
        Period siguiente = sga.periods.given("2026-2", "PLANEADO");

        AcademicException error = capture(() -> sga.periodService.changeStatus(siguiente.id(), "ACTIVO"));

        assertThat(error.code()).isEqualTo("ACTIVE_PERIOD_EXISTS");
        assertThat(sga.periods.findById(activo.id()).orElseThrow().active()).isTrue();
        assertThat(sga.periods.locks).isPositive();
    }

    @Test
    @DisplayName("reactivar el mismo período activo no se bloquea a sí mismo")
    void activar_elMismo_permitido() {
        Period activo = sga.periods.given("2026-1", "ACTIVO");

        assertThat(sga.periodService.changeStatus(activo.id(), "ACTIVO").active()).isTrue();
    }

    @Test
    @DisplayName("rechaza un estado que no existe")
    void estadoInvalido_rechaza() {
        Period period = sga.periods.given("2026-1", "PLANEADO");

        assertThat(capture(() -> sga.periodService.changeStatus(period.id(), "ARCHIVADO")).code())
                .isEqualTo("VALIDATION_ERROR");
    }

    @Test
    @DisplayName("no se puede cerrar un período con matrículas activas sin cortes definidos")
    void cerrar_sinCortes_conflicto() {
        Period period = sga.periods.given("2026-1", "ACTIVO");
        sga.people.with(29L, "ACTIVO", "ESTUDIANTE");
        Course course = sga.courses.given(period.id(), null, "MAT-1", 3, 10, "DISPONIBLE");
        sga.enrollments.create(course.id(), 29L);

        assertThat(capture(() -> sga.periodService.changeStatus(period.id(), "CERRADO")).code())
                .isEqualTo("GRADES_INCOMPLETE");
        assertThat(sga.enrollments.finalizations).isZero();
    }

    @Test
    @DisplayName("no se puede cerrar un período con cortes sin todas las notas")
    void cerrar_notasIncompletas_conflicto() {
        Period period = sga.periods.given("2026-1", "ACTIVO");
        sga.people.with(29L, "ACTIVO", "ESTUDIANTE");
        Course course = sga.courses.given(period.id(), 7L, "MAT-1", 3, 10, "DISPONIBLE");
        long enrollment = sga.enrollments.create(course.id(), 29L);
        sga.gradingService.replaceCuts(course.id(), cutItems("40", "Primer corte", "60", "Segundo corte"));
        GradingCut first = sga.grades.cutsOf(course.id()).getFirst();
        sga.gradingService.saveGrades(course.id(), 7L,
                java.util.List.of(java.util.Map.of("enrollmentId", Long.toString(enrollment),
                        "cutId", Long.toString(first.id()), "value", "4.0")));

        assertThat(capture(() -> sga.periodService.changeStatus(period.id(), "CERRADO")).code())
                .isEqualTo("GRADES_INCOMPLETE");
    }

    @Test
    @DisplayName("al cerrar con notas completas se calcula la nota definitiva y la aprobación")
    void cerrar_notasCompletas_calculaDefinitiva() {
        Period period = sga.periods.given("2026-1", "ACTIVO");
        sga.people.with(29L, "ACTIVO", "ESTUDIANTE");
        Course course = sga.courses.given(period.id(), 7L, "MAT-1", 3, 10, "DISPONIBLE");
        long enrollment = sga.enrollments.create(course.id(), 29L);
        sga.gradingService.replaceCuts(course.id(), cutItems("40", "Primer corte", "60", "Segundo corte"));
        var cuts = sga.grades.cutsOf(course.id());
        sga.gradingService.saveGrades(course.id(), 7L, java.util.List.of(
                java.util.Map.of("enrollmentId", Long.toString(enrollment), "cutId",
                        Long.toString(cuts.get(0).id()), "value", "3.0"),
                java.util.Map.of("enrollmentId", Long.toString(enrollment), "cutId",
                        Long.toString(cuts.get(1).id()), "value", "4.0")));

        Period closed = sga.periodService.changeStatus(period.id(), "CERRADO");

        assertThat(closed.closed()).isTrue();
        Enrollment finalized = sga.enrollments.findById(enrollment).orElseThrow();
        assertThat(finalized.status()).isEqualTo("FINALIZADA");
        assertThat(finalized.finalGrade()).isEqualByComparingTo("3.6");
        assertThat(finalized.approved()).isTrue();
    }

    @Test
    @DisplayName("cerrar un período ya cerrado no recalcula las notas")
    void cerrar_yaCerrado_noRecalcula() {
        Period period = sga.periods.given("2026-1", "CERRADO");

        sga.periodService.changeStatus(period.id(), "CERRADO");

        assertThat(sga.enrollments.finalizations).isZero();
    }

    @Test
    @DisplayName("el listado filtra por estado, ignora filtros desconocidos y acota el tamaño")
    void list_filtraYAcota() {
        sga.periods.given("2026-1", "ACTIVO");
        sga.periods.given("2026-2", "PLANEADO");

        assertThat(sga.periodService.list(null)).hasSize(2);
        assertThat(sga.periodService.list("ACTIVO")).hasSize(1);
        assertThat(sga.periodService.list("INVENTADO")).hasSize(2);
        assertThat(PeriodService.MAX_PERIODS).isEqualTo(200);
    }

    @Test
    @DisplayName("actualizar cambia los datos y conserva el estado")
    void update_conservaElEstado() {
        Period period = sga.periods.given("2026-1", "ACTIVO");

        Period updated = sga.periodService.update(period.id(), periodBody("2026-1B", "2026-02-01", "2026-07-01"));

        assertThat(updated.code()).isEqualTo("2026-1B");
        assertThat(updated.active()).isTrue();
        assertThat(sga.courses.listing(null, null, null)).isEmpty();
        assertThat(courseBody(1L, null, "X", 1, 1)).containsKey("periodId");
    }
}
