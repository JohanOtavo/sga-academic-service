package edu.sga.academic.domain;

import static edu.sga.academic.domain.AcademicFixture.capture;
import static edu.sga.academic.domain.AcademicFixture.courseBody;
import static org.assertj.core.api.Assertions.assertThat;

import edu.sga.academic.domain.AcademicException.Kind;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** Reglas de curso: docente elegible, cupo coherente y publicación solo en período activo. */
class CourseServiceTest {
    private AcademicFixture sga;
    private Period period;

    @BeforeEach
    void setUp() {
        sga = new AcademicFixture();
        period = sga.periods.given("2026-1", "ACTIVO");
        sga.people.with(7L, "ACTIVO", "DOCENTE");
    }

    @Test
    @DisplayName("registra un curso con docente activo y lo deja en estado CREADO")
    void create_conDocenteActivo() {
        Course created = sga.courseService.create(courseBody(period.id(), 7L, "mat-101", 3, 30));

        assertThat(created.code()).isEqualTo("MAT-101");
        assertThat(created.status()).isEqualTo("CREADO");
        assertThat(created.teacherPersonId()).isEqualTo(7L);
        assertThat(created.enrolled()).isZero();
    }

    @Test
    @DisplayName("el curso puede quedar sin docente asignado")
    void create_sinDocente() {
        assertThat(sga.courseService.create(courseBody(period.id(), null, "MAT-102", 3, 30)).teacherPersonId())
                .isNull();
    }

    @Test
    @DisplayName("un docente inactivo o que no es docente no se puede asignar")
    void create_docenteNoElegible_rechaza() {
        sga.people.with(8L, "INACTIVO", "DOCENTE").with(9L, "ACTIVO", "ESTUDIANTE");

        assertThat(capture(() -> sga.courseService.create(courseBody(period.id(), 8L, "MAT-1", 3, 30))).code())
                .isEqualTo("TEACHER_NOT_ELIGIBLE");
        assertThat(capture(() -> sga.courseService.create(courseBody(period.id(), 9L, "MAT-2", 3, 30))).kind())
                .isEqualTo(Kind.UNPROCESSABLE);
    }

    @Test
    @DisplayName("si el servicio de personas no responde, el curso no se crea")
    void create_personasCaido_degradaConClaridad() {
        sga.people.available = false;

        assertThat(capture(() -> sga.courseService.create(courseBody(period.id(), 7L, "MAT-1", 3, 30))).kind())
                .isEqualTo(Kind.UNAVAILABLE);
        assertThat(sga.courses.listing(null, null, null)).isEmpty();
    }

    @Test
    @DisplayName("un período inexistente impide crear el curso")
    void create_periodoInexistente_noEncontrado() {
        assertThat(capture(() -> sga.courseService.create(courseBody(404L, 7L, "MAT-1", 3, 30))).code())
                .isEqualTo("PERIOD_NOT_FOUND");
    }

    @Test
    @DisplayName("rechaza créditos y cupo fuera de rango, y código o nombre vacíos")
    void create_datosInvalidos_rechaza() {
        assertThat(capture(() -> sga.courseService.create(courseBody(period.id(), 7L, "MAT-1", 11, 30))).code())
                .isEqualTo("VALIDATION_ERROR");
        assertThat(capture(() -> sga.courseService.create(courseBody(period.id(), 7L, "MAT-1", 3, 10_001))).code())
                .isEqualTo("VALIDATION_ERROR");
        assertThat(capture(() -> sga.courseService.create(courseBody(period.id(), 7L, "MAT-1", 0, 30))).code())
                .isEqualTo("VALIDATION_ERROR");
        assertThat(capture(() -> sga.courseService.create(courseBody(period.id(), 7L, "", 3, 30))).code())
                .isEqualTo("VALIDATION_ERROR");
    }

    @Test
    @DisplayName("un código repetido en el mismo período produce conflicto")
    void create_codigoRepetido_conflicto() {
        sga.courseService.create(courseBody(period.id(), 7L, "MAT-1", 3, 30));

        assertThat(capture(() -> sga.courseService.create(courseBody(period.id(), 7L, "MAT-1", 4, 20))).code())
                .isEqualTo("COURSE_CODE_EXISTS");
    }

    @Test
    @DisplayName("no se puede bajar el cupo por debajo de las matrículas confirmadas")
    void update_cupoMenorQueMatriculas_conflicto() {
        sga.people.with(29L, "ACTIVO", "ESTUDIANTE").with(30L, "ACTIVO", "ESTUDIANTE");
        Course course = sga.courses.given(period.id(), 7L, "MAT-1", 3, 30, "DISPONIBLE");
        sga.enrollments.create(course.id(), 29L);
        sga.enrollments.create(course.id(), 30L);

        assertThat(capture(() -> sga.courseService.update(course.id(),
                courseBody(period.id(), 7L, "MAT-1", 3, 1))).code()).isEqualTo("CAPACITY_BELOW_ENROLLMENT");
        assertThat(sga.courseService.get(course.id()).capacity()).isEqualTo(30);
    }

    @Test
    @DisplayName("no se puede mover de período un curso con historial de matrículas")
    void update_moverConHistorial_conflicto() {
        Period otro = sga.periods.given("2026-2", "PLANEADO");
        sga.people.with(29L, "ACTIVO", "ESTUDIANTE");
        Course course = sga.courses.given(period.id(), 7L, "MAT-1", 3, 30, "DISPONIBLE");
        long enrollment = sga.enrollments.create(course.id(), 29L);
        sga.enrollments.cancel(enrollment);

        assertThat(capture(() -> sga.courseService.update(course.id(),
                courseBody(otro.id(), 7L, "MAT-1", 3, 30))).code()).isEqualTo("COURSE_PERIOD_HAS_HISTORY");
    }

    @Test
    @DisplayName("un curso sin matrículas sí se puede mover de período")
    void update_moverSinHistorial_permitido() {
        Period otro = sga.periods.given("2026-2", "PLANEADO");
        Course course = sga.courses.given(period.id(), 7L, "MAT-1", 3, 30, "CREADO");

        assertThat(sga.courseService.update(course.id(), courseBody(otro.id(), 7L, "MAT-1", 3, 30)).periodId())
                .isEqualTo(otro.id());
    }

    @Test
    @DisplayName("solo se puede publicar un curso cuyo período está activo")
    void publicar_periodoNoActivo_conflicto() {
        Period planeado = sga.periods.given("2026-2", "PLANEADO");
        Course course = sga.courses.given(planeado.id(), 7L, "MAT-1", 3, 30, "CREADO");

        assertThat(capture(() -> sga.courseService.changeStatus(course.id(), "DISPONIBLE")).code())
                .isEqualTo("PERIOD_NOT_ACTIVE");
        assertThat(sga.courseService.changeStatus(course.id(), "INACTIVO").status()).isEqualTo("INACTIVO");
    }

    @Test
    @DisplayName("publicar en período activo deja el curso disponible")
    void publicar_periodoActivo_permitido() {
        Course course = sga.courses.given(period.id(), 7L, "MAT-1", 3, 30, "CREADO");

        assertThat(sga.courseService.changeStatus(course.id(), "DISPONIBLE").available()).isTrue();
    }

    @Test
    @DisplayName("rechaza un estado de curso que no existe")
    void estadoInvalido_rechaza() {
        Course course = sga.courses.given(period.id(), 7L, "MAT-1", 3, 30, "CREADO");

        assertThat(capture(() -> sga.courseService.changeStatus(course.id(), "ARCHIVADO")).code())
                .isEqualTo("VALIDATION_ERROR");
    }

    @Test
    @DisplayName("el listado filtra por período, estado y texto, e ignora filtros desconocidos")
    void list_filtra() {
        sga.courses.given(period.id(), 7L, "MAT-1", 3, 30, "DISPONIBLE");
        sga.courses.given(period.id(), 7L, "FIS-1", 4, 25, "CREADO");

        assertThat(sga.courseService.list(null, null, null)).hasSize(2);
        assertThat(sga.courseService.list(period.id(), null, null)).hasSize(2);
        assertThat(sga.courseService.list(404L, null, null)).isEmpty();
        assertThat(sga.courseService.list(null, "DISPONIBLE", null)).hasSize(1);
        assertThat(sga.courseService.list(null, "INVENTADO", null)).hasSize(2);
        assertThat(sga.courseService.list(null, null, "fis")).hasSize(1);
    }

    @Test
    @DisplayName("el docente solo accede a los cursos que son suyos")
    void ownedBy_otroDocente_prohibido() {
        sga.people.with(8L, "ACTIVO", "DOCENTE");
        Course mio = sga.courses.given(period.id(), 7L, "MAT-1", 3, 30, "DISPONIBLE");
        Course ajeno = sga.courses.given(period.id(), 8L, "FIS-1", 3, 30, "DISPONIBLE");
        Course sinDocente = sga.courses.given(period.id(), null, "QUI-1", 3, 30, "DISPONIBLE");

        assertThat(sga.courseService.ownedBy(mio.id(), 7L).id()).isEqualTo(mio.id());
        assertThat(capture(() -> sga.courseService.ownedBy(ajeno.id(), 7L)).code()).isEqualTo("COURSE_NOT_ASSIGNED");
        assertThat(capture(() -> sga.courseService.ownedBy(sinDocente.id(), 7L)).kind()).isEqualTo(Kind.FORBIDDEN);
        assertThat(sga.courseService.taughtBy(7L)).singleElement().extracting(Course::id).isEqualTo(mio.id());
    }

    @Test
    @DisplayName("un curso inexistente produce NOT_FOUND")
    void inexistente_noEncontrado() {
        assertThat(capture(() -> sga.courseService.get(404L)).code()).isEqualTo("COURSE_NOT_FOUND");
        assertThat(capture(() -> sga.courseService.update(404L, courseBody(period.id(), 7L, "X", 3, 30))).code())
                .isEqualTo("COURSE_NOT_FOUND");
    }
}
