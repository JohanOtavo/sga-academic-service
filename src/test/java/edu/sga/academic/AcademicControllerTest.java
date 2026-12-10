package edu.sga.academic;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import edu.sga.academic.domain.AcademicException;
import edu.sga.academic.domain.AcademicException.Kind;
import edu.sga.academic.domain.Course;
import edu.sga.academic.domain.CourseService;
import edu.sga.academic.domain.Enrollment;
import edu.sga.academic.domain.EnrollmentService;
import edu.sga.academic.domain.GradeEntry;
import edu.sga.academic.domain.GradingCut;
import edu.sga.academic.domain.GradingService;
import edu.sga.academic.domain.Period;
import edu.sga.academic.domain.PeriodService;
import edu.sga.academic.domain.StudentEnrollment;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/** Contrato HTTP del servicio académico, con el negocio sustituido por dobles. */
class AcademicControllerTest {
    private static final String KEY = "sga-test:request-0001";

    private MockMvc mvc;
    private PeriodService periods;
    private CourseService courses;
    private EnrollmentService enrollments;
    private GradingService grading;
    private RequestSecurity security;

    @BeforeEach
    void setUp() {
        periods = mock(PeriodService.class);
        courses = mock(CourseService.class);
        enrollments = mock(EnrollmentService.class);
        grading = mock(GradingService.class);
        security = mock(RequestSecurity.class);
        mvc = MockMvcBuilders
                .standaloneSetup(new AcademicController(periods, courses, enrollments, grading, security))
                .setControllerAdvice(new ApiExceptionHandler()).build();
    }

    private static Period period() {
        return new Period(1L, "2026-1", "Primer semestre", LocalDate.of(2026, 1, 15), LocalDate.of(2026, 6, 15),
                "ACTIVO");
    }

    private static Course course() {
        return new Course(5L, 1L, "2026-1", "Primer semestre", "ACTIVO", 7L, "MAT-1", "Cálculo", 3, 30, 2,
                "DISPONIBLE", OffsetDateTime.parse("2026-01-20T08:00:00Z"));
    }

    private static Enrollment enrollment() {
        return new Enrollment(11L, 5L, 29L, "ACTIVA", OffsetDateTime.parse("2026-01-21T09:00:00Z"), null, null,
                null);
    }

    @Test
    @DisplayName("el listado de períodos devuelve las fechas en formato ISO")
    void periodos_formatoIso() throws Exception {
        when(periods.list(any())).thenReturn(List.of(period()));

        mvc.perform(get("/v1/academic/periods"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].periodId").value("1"))
                .andExpect(jsonPath("$.items[0].startDate").value("2026-01-15"))
                .andExpect(jsonPath("$.items[0].status").value("ACTIVO"));
    }

    @Test
    @DisplayName("crear un período responde 201")
    void crearPeriodo_201() throws Exception {
        when(periods.create(any())).thenReturn(period());

        mvc.perform(post("/v1/academic/periods").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"2026-1\",\"name\":\"Primer semestre\","
                                + "\"startDate\":\"2026-01-15\",\"endDate\":\"2026-06-15\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("2026-1"));
    }

    @Test
    @DisplayName("activar un segundo período responde 409")
    void activarSegundoPeriodo_409() throws Exception {
        when(periods.changeStatus(anyLong(), any())).thenThrow(new AcademicException(Kind.CONFLICT,
                "ACTIVE_PERIOD_EXISTS", "Cierra el período activo antes de activar otro."));

        mvc.perform(patch("/v1/academic/periods/2/status").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"ACTIVO\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ACTIVE_PERIOD_EXISTS"));
    }

    @Test
    @DisplayName("actualizar un período inexistente responde 404")
    void actualizarPeriodo_404() throws Exception {
        when(periods.update(anyLong(), any())).thenThrow(
                new AcademicException(Kind.NOT_FOUND, "PERIOD_NOT_FOUND", "No se encontró el período."));

        mvc.perform(patch("/v1/academic/periods/404").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("el listado de cursos pasa los filtros al negocio y expone el cupo ocupado")
    void cursos_pasaFiltros() throws Exception {
        when(courses.list(eq(1L), eq("DISPONIBLE"), eq("cal"))).thenReturn(List.of(course()));

        mvc.perform(get("/v1/academic/courses?periodId=1&status=DISPONIBLE&search=cal"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].courseId").value("5"))
                .andExpect(jsonPath("$.items[0].teacherPersonId").value("7"))
                .andExpect(jsonPath("$.items[0].enrolled").value(2))
                .andExpect(jsonPath("$.items[0].createdAt").value("2026-01-20T08:00Z"));
        verify(courses).list(1L, "DISPONIBLE", "cal");
    }

    @Test
    @DisplayName("crear un curso responde 201")
    void crearCurso_201() throws Exception {
        when(courses.create(any())).thenReturn(course());

        mvc.perform(post("/v1/academic/courses").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.code").value("MAT-1"));
    }

    @Test
    @DisplayName("un docente no elegible responde 422")
    void docenteNoElegible_422() throws Exception {
        when(courses.create(any())).thenThrow(new AcademicException(Kind.UNPROCESSABLE, "TEACHER_NOT_ELIGIBLE",
                "Asigna un docente activo."));

        mvc.perform(post("/v1/academic/courses").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value("TEACHER_NOT_ELIGIBLE"));
    }

    @Test
    @DisplayName("si el servicio de personas no responde, el curso responde 503")
    void personasCaido_503() throws Exception {
        when(courses.create(any())).thenThrow(new AcademicException(Kind.UNAVAILABLE,
                "PEOPLE_SERVICE_UNAVAILABLE", "No fue posible validar la persona."));

        mvc.perform(post("/v1/academic/courses").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isServiceUnavailable());
    }

    @Test
    @DisplayName("matricular responde 201 y guarda la respuesta para el reintento")
    void matricular_201_yGuarda() throws Exception {
        when(enrollments.enroll(eq(5L), any(), eq(KEY), anyString()))
                .thenReturn(new EnrollmentService.Outcome(enrollment(), null, false));

        mvc.perform(post("/v1/academic/courses/5/enrollments").header("Idempotency-Key", KEY)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"studentPersonId\":\"29\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.enrollmentId").value("11"))
                .andExpect(jsonPath("$.status").value("ACTIVA"));
        verify(enrollments).remember(eq("enrollment:create"), eq(KEY), anyString(), eq(201), any());
    }

    @Test
    @DisplayName("un reintento con la misma clave devuelve la respuesta guardada sin volver a guardar")
    void matricular_reintento_reproduce() throws Exception {
        when(enrollments.enroll(anyLong(), any(), anyString(), anyString())).thenReturn(
                new EnrollmentService.Outcome(null, Map.of("enrollmentId", "11", "status", "ACTIVA"), true));

        mvc.perform(post("/v1/academic/courses/5/enrollments").header("Idempotency-Key", KEY)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"studentPersonId\":\"29\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.enrollmentId").value("11"));
        verify(enrollments, never()).remember(anyString(), anyString(), anyString(), eq(201), any());
    }

    @Test
    @DisplayName("matricular sin clave de idempotencia responde 400")
    void matricular_sinClave_400() throws Exception {
        when(enrollments.enroll(anyLong(), any(), any(), anyString())).thenThrow(new AcademicException(
                Kind.VALIDATION, "IDEMPOTENCY_KEY_REQUIRED", "Incluye una clave de idempotencia válida."));

        mvc.perform(post("/v1/academic/courses/5/enrollments").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"studentPersonId\":\"29\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REQUIRED"));
    }

    @Test
    @DisplayName("un curso lleno responde 409")
    void cursoLleno_409() throws Exception {
        when(enrollments.enroll(anyLong(), any(), anyString(), anyString())).thenThrow(
                new AcademicException(Kind.CONFLICT, "COURSE_FULL", "El curso no tiene cupos disponibles."));

        mvc.perform(post("/v1/academic/courses/5/enrollments").header("Idempotency-Key", KEY)
                        .contentType(MediaType.APPLICATION_JSON).content("{\"studentPersonId\":\"29\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("COURSE_FULL"));
    }

    @Test
    @DisplayName("cancelar responde 200 con la matrícula cancelada")
    void cancelar_200() throws Exception {
        Enrollment cancelled = new Enrollment(11L, 5L, 29L, "CANCELADA",
                OffsetDateTime.parse("2026-01-21T09:00:00Z"), OffsetDateTime.parse("2026-02-01T09:00:00Z"), null,
                null);
        when(enrollments.cancel(eq(11L), eq(KEY), anyString()))
                .thenReturn(new EnrollmentService.Outcome(cancelled, null, false));

        mvc.perform(patch("/v1/academic/enrollments/11/cancel").header("Idempotency-Key", KEY))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("CANCELADA"))
                .andExpect(jsonPath("$.cancelledAt").value("2026-02-01T09:00Z"));
    }

    @Test
    @DisplayName("los cortes exigen rol de administrador y no se consultan si falta")
    void cortes_exigenAdministrador() throws Exception {
        doThrow(new AcademicException(Kind.FORBIDDEN, "ROLE_REQUIRED", "No tienes permiso para esta operación."))
                .when(security).requireRole(any(), eq("ADMINISTRADOR"));

        mvc.perform(patch("/v1/academic/courses/5/cuts").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[]}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("ROLE_REQUIRED"));
        verify(grading, never()).replaceCuts(anyLong(), any());
    }

    @Test
    @DisplayName("el listado de cortes informa cuántas notas hay y si se puede editar")
    void cortes_informanEdicion() throws Exception {
        when(grading.cutsOf(5L)).thenReturn(new GradingService.CutSheet(
                List.of(new GradingCut(3L, 1, new BigDecimal("100.00"), "Único corte")), 4, false));

        mvc.perform(get("/v1/academic/courses/5/cuts"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.gradeCount").value(4))
                .andExpect(jsonPath("$.canEdit").value(false))
                .andExpect(jsonPath("$.items[0].cutId").value("3"));
    }

    @Test
    @DisplayName("los endpoints de docente exigen el rol y la persona de la sesión")
    void docente_exigeRolYPersona() throws Exception {
        doThrow(new AcademicException(Kind.FORBIDDEN, "ROLE_REQUIRED", "No tienes permiso para esta operación."))
                .when(security).requireRole(any(), eq("DOCENTE"));

        mvc.perform(get("/v1/academic/teacher/courses")).andExpect(status().isForbidden());
        mvc.perform(get("/v1/academic/teacher/courses/5/gradebook")).andExpect(status().isForbidden());
        verify(courses, never()).taughtBy(anyLong());
        verify(grading, never()).gradebook(anyLong(), anyLong());
    }

    @Test
    @DisplayName("la planilla devuelve cortes y alumnos con la nota como texto")
    void planilla_devuelveNotas() throws Exception {
        when(security.authorizedPerson(any())).thenReturn(7L);
        when(grading.gradebook(5L, 7L)).thenReturn(new GradingService.Gradebook(course(),
                List.of(new GradingCut(3L, 1, new BigDecimal("100.00"), "Único corte")),
                List.of(new GradingService.StudentRow(11L, 29L, "Ana Gómez",
                        List.of(new GradeEntry(3L, 1, new BigDecimal("100.00"), "Único corte",
                                new BigDecimal("4.5"), "REGISTRADA"))))));

        mvc.perform(get("/v1/academic/teacher/courses/5/gradebook"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.students[0].studentName").value("Ana Gómez"))
                .andExpect(jsonPath("$.students[0].grades[0].value").value("4.5"))
                .andExpect(jsonPath("$.course.courseId").value("5"));
    }

    @Test
    @DisplayName("guardar notas con el período cerrado responde 409")
    void guardarNotas_periodoCerrado_409() throws Exception {
        when(security.authorizedPerson(any())).thenReturn(7L);
        when(grading.saveGrades(anyLong(), anyLong(), any())).thenThrow(new AcademicException(Kind.CONFLICT,
                "PERIOD_NOT_ACTIVE", "El período no está activo; las notas son de solo lectura."));

        mvc.perform(patch("/v1/academic/teacher/courses/5/grades").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"items\":[]}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("PERIOD_NOT_ACTIVE"));
    }

    @Test
    @DisplayName("sin sesión válida los endpoints de estudiante responden 401")
    void estudiante_sinSesion_401() throws Exception {
        when(security.authorizedPerson(any())).thenThrow(new AcademicException(Kind.UNAUTHENTICATED,
                "SESSION_REQUIRED", "La sesión no identifica una persona válida."));

        mvc.perform(get("/v1/academic/student/courses")).andExpect(status().isUnauthorized());
        mvc.perform(get("/v1/academic/student/grades")).andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("el informe del estudiante expone la nota ponderada y el promedio como texto")
    void estudiante_informe() throws Exception {
        when(security.authorizedPerson(any())).thenReturn(29L);
        StudentEnrollment row = new StudentEnrollment(11L, "ACTIVA", null, null, 5L, "MAT-1", "Cálculo", 3, 1L,
                "2026-1", "Primer semestre", "ACTIVO");
        when(grading.studentReport(29L)).thenReturn(new GradingService.StudentReport(
                List.of(new GradingService.StudentCourse(row, List.of(), new BigDecimal("3.6"), true)),
                List.of(new GradingService.PeriodAverage(row, new BigDecimal("3.6"))), new BigDecimal("3.6")));

        mvc.perform(get("/v1/academic/student/grades"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].weightedContribution").value("3.6"))
                .andExpect(jsonPath("$.items[0].complete").value(true))
                .andExpect(jsonPath("$.periodAverage").value("3.6"))
                .andExpect(jsonPath("$.periodAverages[0].average").value("3.6"));
    }

    @Test
    @DisplayName("el listado de matrículas de un curso inexistente responde 404")
    void matriculasDeCurso_404() throws Exception {
        when(enrollments.ofCourse(anyLong())).thenThrow(
                new AcademicException(Kind.NOT_FOUND, "COURSE_NOT_FOUND", "No se encontró el curso."));

        mvc.perform(get("/v1/academic/courses/404/enrollments")).andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("un fallo inesperado responde 500 sin filtrar detalles técnicos")
    void inesperado_500() throws Exception {
        when(periods.list(any())).thenThrow(new IllegalStateException("conexion jdbc rota"));

        mvc.perform(get("/v1/academic/periods"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.message")
                        .value(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("jdbc"))));
    }

    @ParameterizedTest
    @CsvSource({"VALIDATION,400", "UNAUTHENTICATED,401", "FORBIDDEN,403", "NOT_FOUND,404", "CONFLICT,409",
            "UNPROCESSABLE,422", "UNAVAILABLE,503"})
    @DisplayName("cada clase de fallo del dominio tiene un único código HTTP")
    void statusOf_cubreTodasLasClases(Kind kind, int expected) {
        org.assertj.core.api.Assertions.assertThat(ApiExceptionHandler.statusOf(kind).value()).isEqualTo(expected);
    }

    @Test
    @DisplayName("el enum de clases de fallo no crece sin que la correspondencia lo acompañe")
    void statusOf_sinClasesSinMapear() {
        for (Kind kind : Kind.values()) {
            org.assertj.core.api.Assertions.assertThat(ApiExceptionHandler.statusOf(kind)).isNotNull();
        }
        org.assertj.core.api.Assertions.assertThat(Kind.values()).hasSize(7);
    }
}
