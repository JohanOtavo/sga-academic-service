package edu.sga.academic;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/v1/academic")
public class AcademicController {
    private final JdbcTemplate jdbc;

    public AcademicController(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    @GetMapping("/periods")
    public Map<String, Object> periods(@RequestParam(required = false) String status) {
        List<Map<String, Object>> rows = status == null || !List.of("PLANEADO", "ACTIVO", "CERRADO").contains(status)
                ? jdbc.queryForList("SELECT * FROM academic_period ORDER BY start_date DESC, id DESC")
                : jdbc.queryForList("SELECT * FROM academic_period WHERE status=? ORDER BY start_date DESC, id DESC", status);
        return Map.of("items", rows.stream().map(this::periodView).toList());
    }

    @PostMapping("/periods")
    @Transactional
    public ResponseEntity<Map<String, Object>> createPeriod(@RequestBody Map<String, Object> body) {
        Map<String, Object> input = periodInput(body);
        try {
            Long id = jdbc.queryForObject("INSERT INTO academic_period(code,name,start_date,end_date) VALUES(?,?,?,?) RETURNING id",
                    Long.class, input.get("code"), input.get("name"), input.get("startDate"), input.get("endDate"));
            return ResponseEntity.status(HttpStatus.CREATED).body(periodView(period(id)));
        } catch (DuplicateKeyException exception) {
            fail(HttpStatus.CONFLICT, "PERIOD_CODE_EXISTS", "Ya existe un período con ese código."); return null;
        }
    }

    @PatchMapping("/periods/{periodId}")
    @Transactional
    public Map<String, Object> updatePeriod(@PathVariable long periodId, @RequestBody Map<String, Object> body) {
        Map<String, Object> input = periodInput(body);
        try {
            int count = jdbc.update("UPDATE academic_period SET code=?,name=?,start_date=?,end_date=?,updated_at=now() WHERE id=?",
                    input.get("code"), input.get("name"), input.get("startDate"), input.get("endDate"), periodId);
            if (count == 0) fail(HttpStatus.NOT_FOUND, "PERIOD_NOT_FOUND", "No se encontró el período.");
            return periodView(period(periodId));
        } catch (DuplicateKeyException exception) {
            fail(HttpStatus.CONFLICT, "PERIOD_CODE_EXISTS", "Ya existe un período con ese código."); return Map.of();
        }
    }

    @PatchMapping("/periods/{periodId}/status")
    @Transactional
    public Map<String, Object> updatePeriodStatus(@PathVariable long periodId, @RequestBody Map<String, Object> body) {
        String status = text(body.get("status"));
        if (!List.of("PLANEADO", "ACTIVO", "CERRADO").contains(status)) fail(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Selecciona un estado válido.");
        period(periodId);
        jdbc.execute("SELECT pg_advisory_xact_lock(761902)");
        Integer activePeriods = jdbc.queryForObject("SELECT count(*) FROM academic_period WHERE status='ACTIVO' AND id<>?", Integer.class, periodId);
        if ("ACTIVO".equals(status) && activePeriods != null && activePeriods > 0) fail(HttpStatus.CONFLICT, "ACTIVE_PERIOD_EXISTS", "Cierra el período activo antes de activar otro.");
        jdbc.update("UPDATE academic_period SET status=?,updated_at=now() WHERE id=?", status, periodId);
        return periodView(period(periodId));
    }

    @GetMapping("/courses")
    public Map<String, Object> courses(@RequestParam(required = false) Long periodId,
            @RequestParam(required = false) String status, @RequestParam(required = false) String search) {
        StringBuilder sql = new StringBuilder("SELECT c.*,p.code AS period_code,p.name AS period_name,p.status AS period_status, "
                + "(SELECT count(*) FROM enrollment e WHERE e.course_id=c.id AND e.status='ACTIVA') AS enrolled "
                + "FROM academic_course c JOIN academic_period p ON p.id=c.period_id WHERE TRUE");
        List<Object> args = new ArrayList<>();
        if (periodId != null) { sql.append(" AND c.period_id=?"); args.add(periodId); }
        if (status != null && List.of("CREADO", "DISPONIBLE", "INACTIVO").contains(status)) { sql.append(" AND c.status=?"); args.add(status); }
        if (search != null && !search.isBlank()) { sql.append(" AND (c.code ILIKE ? OR c.name ILIKE ?)"); args.add("%" + search.trim() + "%"); args.add("%" + search.trim() + "%"); }
        sql.append(" ORDER BY p.start_date DESC,c.code");
        return Map.of("items", jdbc.queryForList(sql.toString(), args.toArray()).stream().map(this::courseView).toList());
    }

    @PostMapping("/courses")
    @Transactional
    public ResponseEntity<Map<String, Object>> createCourse(@RequestBody Map<String, Object> body) {
        Map<String, Object> input = courseInput(body);
        period((Long) input.get("periodId"));
        verifyTeacher((Long) input.get("teacherPersonId"));
        try {
            Long id = jdbc.queryForObject("INSERT INTO academic_course(period_id,teacher_person_id,code,name,credits,capacity) VALUES(?,?,?,?,?,?) RETURNING id",
                    Long.class, input.get("periodId"), input.get("teacherPersonId"), input.get("code"), input.get("name"), input.get("credits"), input.get("capacity"));
            return ResponseEntity.status(HttpStatus.CREATED).body(courseView(course((Long) id)));
        } catch (DuplicateKeyException exception) {
            fail(HttpStatus.CONFLICT, "COURSE_CODE_EXISTS", "Ya existe un curso con ese código en el período."); return null;
        }
    }

    @PatchMapping("/courses/{courseId}")
    @Transactional
    public Map<String, Object> updateCourse(@PathVariable long courseId, @RequestBody Map<String, Object> body) {
        Map<String, Object> input = courseInput(body);
        Map<String, Object> current = course(courseId);
        period((Long) input.get("periodId"));
        verifyTeacher((Long) input.get("teacherPersonId"));
        if (!current.get("period_id").toString().equals(input.get("periodId").toString())) {
            Integer history = jdbc.queryForObject("SELECT count(*) FROM enrollment WHERE course_id=?", Integer.class, courseId);
            if (history != null && history > 0) fail(HttpStatus.CONFLICT, "COURSE_PERIOD_HAS_HISTORY", "No se puede mover de período un curso que ya tiene historial de matrículas.");
        }
        Integer enrolled = jdbc.queryForObject("SELECT count(*) FROM enrollment WHERE course_id=? AND status='ACTIVA'", Integer.class, courseId);
        if ((Integer) input.get("capacity") < (enrolled == null ? 0 : enrolled)) fail(HttpStatus.CONFLICT, "CAPACITY_BELOW_ENROLLMENT", "El cupo no puede quedar por debajo de las matrículas confirmadas.");
        try {
            jdbc.update("UPDATE academic_course SET period_id=?,teacher_person_id=?,code=?,name=?,credits=?,capacity=?,updated_at=now() WHERE id=?",
                    input.get("periodId"), input.get("teacherPersonId"), input.get("code"), input.get("name"), input.get("credits"), input.get("capacity"), courseId);
            return courseView(course(courseId));
        } catch (DuplicateKeyException exception) {
            fail(HttpStatus.CONFLICT, "COURSE_CODE_EXISTS", "Ya existe un curso con ese código en el período."); return Map.of();
        }
    }

    @PatchMapping("/courses/{courseId}/status")
    @Transactional
    public Map<String, Object> updateCourseStatus(@PathVariable long courseId, @RequestBody Map<String, Object> body) {
        String status = text(body.get("status"));
        if (!List.of("CREADO", "DISPONIBLE", "INACTIVO").contains(status)) fail(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Selecciona un estado válido.");
        Map<String, Object> course = course(courseId);
        if ("DISPONIBLE".equals(status) && !"ACTIVO".equals(course.get("period_status"))) fail(HttpStatus.CONFLICT, "PERIOD_NOT_ACTIVE", "Activa el período antes de publicar sus cursos.");
        jdbc.update("UPDATE academic_course SET status=?,updated_at=now() WHERE id=?", status, courseId);
        return courseView(course(courseId));
    }

    @GetMapping("/courses/{courseId}/enrollments")
    public Map<String, Object> enrollments(@PathVariable long courseId) {
        course(courseId);
        return Map.of("items", jdbc.queryForList("SELECT id,course_id,student_person_id,status,enrolled_at,cancelled_at FROM enrollment WHERE course_id=? ORDER BY enrolled_at DESC,id DESC", courseId)
                .stream().map(this::enrollmentView).toList());
    }

    @PostMapping("/courses/{courseId}/enrollments")
    @Transactional
    public ResponseEntity<Map<String, Object>> enroll(@PathVariable long courseId, @RequestBody Map<String, Object> body) {
        long studentId = number(body.get("studentPersonId"), "studentPersonId");
        jdbc.queryForObject("SELECT id FROM academic_course WHERE id=? FOR UPDATE", Long.class, courseId);
        Map<String, Object> course = course(courseId);
        if (!"ACTIVO".equals(course.get("period_status")) || !"DISPONIBLE".equals(course.get("status"))) fail(HttpStatus.CONFLICT, "COURSE_NOT_AVAILABLE", "El curso debe estar disponible en un período activo.");
        jdbc.execute("SELECT pg_advisory_xact_lock(" + studentId + ")");
        Map<String, Object> student = person(studentId);
        if (!"ACTIVO".equals(student.get("status")) || !"ESTUDIANTE".equals(student.get("category"))) fail(HttpStatus.UNPROCESSABLE_ENTITY, "STUDENT_NOT_ELIGIBLE", "La persona debe ser un estudiante activo.");
        Integer duplicate = jdbc.queryForObject("SELECT count(*) FROM enrollment WHERE course_id=? AND student_person_id=? AND status='ACTIVA'", Integer.class, courseId, studentId);
        if (duplicate != null && duplicate > 0) fail(HttpStatus.CONFLICT, "ENROLLMENT_EXISTS", "El estudiante ya está matriculado en este curso.");
        Integer coursesTaken = jdbc.queryForObject("SELECT count(*) FROM enrollment e JOIN academic_course c ON c.id=e.course_id WHERE c.period_id=? AND e.student_person_id=? AND e.status='ACTIVA'", Integer.class, course.get("period_id"), studentId);
        if (coursesTaken != null && coursesTaken >= 7) fail(HttpStatus.CONFLICT, "STUDENT_COURSE_LIMIT", "El estudiante alcanzó el límite de siete cursos en el período.");
        Integer enrolled = jdbc.queryForObject("SELECT count(*) FROM enrollment WHERE course_id=? AND status='ACTIVA'", Integer.class, courseId);
        if (enrolled != null && enrolled >= (Integer) course.get("capacity")) fail(HttpStatus.CONFLICT, "COURSE_FULL", "El curso no tiene cupos disponibles.");
        Long id = jdbc.queryForObject("INSERT INTO enrollment(course_id,student_person_id) VALUES(?,?) RETURNING id", Long.class, courseId, studentId);
        return ResponseEntity.status(HttpStatus.CREATED).body(enrollmentView(jdbc.queryForMap("SELECT * FROM enrollment WHERE id=?", id)));
    }

    @PatchMapping("/enrollments/{enrollmentId}/cancel")
    @Transactional
    public Map<String, Object> cancel(@PathVariable long enrollmentId) {
        Map<String, Object> enrollment;
        try { enrollment = jdbc.queryForMap("SELECT * FROM enrollment WHERE id=? FOR UPDATE", enrollmentId); }
        catch (org.springframework.dao.EmptyResultDataAccessException exception) { fail(HttpStatus.NOT_FOUND, "ENROLLMENT_NOT_FOUND", "No se encontró la matrícula."); return Map.of(); }
        if (!"ACTIVA".equals(enrollment.get("status"))) fail(HttpStatus.CONFLICT, "ENROLLMENT_ALREADY_CANCELLED", "La matrícula ya fue cancelada.");
        jdbc.update("UPDATE enrollment SET status='CANCELADA',cancelled_at=now() WHERE id=?", enrollmentId);
        return enrollmentView(jdbc.queryForMap("SELECT * FROM enrollment WHERE id=?", enrollmentId));
    }

    private Map<String, Object> period(long id) {
        try { return jdbc.queryForMap("SELECT * FROM academic_period WHERE id=?", id); }
        catch (org.springframework.dao.EmptyResultDataAccessException exception) { fail(HttpStatus.NOT_FOUND, "PERIOD_NOT_FOUND", "No se encontró el período."); return Map.of(); }
    }

    private Map<String, Object> course(long id) {
        try { return jdbc.queryForMap("SELECT c.*,p.code AS period_code,p.name AS period_name,p.status AS period_status,(SELECT count(*) FROM enrollment e WHERE e.course_id=c.id AND e.status='ACTIVA') AS enrolled FROM academic_course c JOIN academic_period p ON p.id=c.period_id WHERE c.id=?", id); }
        catch (org.springframework.dao.EmptyResultDataAccessException exception) { fail(HttpStatus.NOT_FOUND, "COURSE_NOT_FOUND", "No se encontró el curso."); return Map.of(); }
    }

    private Map<String, Object> periodInput(Map<String, Object> body) {
        String code = text(body.get("code")).trim().toUpperCase();
        String name = text(body.get("name")).trim();
        LocalDate start = date(body.get("startDate")); LocalDate end = date(body.get("endDate"));
        if (code.isBlank() || code.length() > 10 || name.isBlank() || name.length() > 60 || start == null || end == null || start.isAfter(end)) fail(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Revisa el código, nombre y rango de fechas del período.");
        return Map.of("code", code, "name", name, "startDate", start, "endDate", end);
    }

    private Map<String, Object> courseInput(Map<String, Object> body) {
        long periodId = number(body.get("periodId"), "periodId");
        Long teacherId = body.get("teacherPersonId") == null || text(body.get("teacherPersonId")).isBlank() ? null : number(body.get("teacherPersonId"), "teacherPersonId");
        String code = text(body.get("code")).trim().toUpperCase(); String name = text(body.get("name")).trim();
        long credits = number(body.get("credits"), "credits"); long capacity = number(body.get("capacity"), "capacity");
        if (code.isBlank() || code.length() > 15 || name.isBlank() || name.length() > 80 || credits < 1 || credits > 10 || capacity < 1 || capacity > 10000) fail(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Revisa período, código, nombre, créditos y cupo.");
        Map<String, Object> result = new java.util.HashMap<>();
        result.put("periodId", periodId); result.put("teacherPersonId", teacherId); result.put("code", code); result.put("name", name); result.put("credits", (int) credits); result.put("capacity", (int) capacity);
        return result;
    }

    private void verifyTeacher(Long teacherId) {
        if (teacherId == null) return;
        Map<String, Object> teacher = person(teacherId);
        if (!"ACTIVO".equals(teacher.get("status")) || !"DOCENTE".equals(teacher.get("category"))) fail(HttpStatus.UNPROCESSABLE_ENTITY, "TEACHER_NOT_ELIGIBLE", "Asigna un docente activo.");
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> person(long id) {
        String url = System.getenv().getOrDefault("PEOPLE_SERVICE_URL", "http://people-service:3000");
        String token = System.getenv().getOrDefault("SERVICE_API_TOKEN", "");
        if (token.length() < 32) fail(HttpStatus.SERVICE_UNAVAILABLE, "PEOPLE_SERVICE_UNAVAILABLE", "No fue posible validar la persona.");
        try {
            Map<String, Object> result = RestClient.create(url).get().uri("/v1/people/{id}", id)
                    .header("X-SGA-Service-Token", token).retrieve().body(Map.class);
            if (result == null) fail(HttpStatus.SERVICE_UNAVAILABLE, "PEOPLE_SERVICE_UNAVAILABLE", "No fue posible validar la persona.");
            return result;
        } catch (RestClientResponseException exception) {
            if (exception.getStatusCode().value() == 404) { fail(HttpStatus.NOT_FOUND, "PERSON_NOT_FOUND", "No se encontró la persona."); }
            fail(HttpStatus.SERVICE_UNAVAILABLE, "PEOPLE_SERVICE_UNAVAILABLE", "No fue posible validar la persona."); return Map.of();
        } catch (RestClientException exception) {
            fail(HttpStatus.SERVICE_UNAVAILABLE, "PEOPLE_SERVICE_UNAVAILABLE", "No fue posible validar la persona."); return Map.of();
        }
    }

    private Map<String, Object> periodView(Map<String, Object> row) {
        return Map.of("periodId", row.get("id").toString(), "code", row.get("code"), "name", row.get("name"), "startDate", row.get("start_date").toString(), "endDate", row.get("end_date").toString(), "status", row.get("status"));
    }

    private Map<String, Object> courseView(Map<String, Object> row) {
        Map<String, Object> result = new java.util.HashMap<>();
        result.put("courseId", row.get("id").toString()); result.put("periodId", row.get("period_id").toString());
        result.put("periodCode", row.get("period_code")); result.put("periodName", row.get("period_name")); result.put("periodStatus", row.get("period_status"));
        result.put("teacherPersonId", row.get("teacher_person_id") == null ? null : row.get("teacher_person_id").toString());
        result.put("code", row.get("code")); result.put("name", row.get("name")); result.put("credits", row.get("credits")); result.put("capacity", row.get("capacity")); result.put("enrolled", row.get("enrolled")); result.put("status", row.get("status")); result.put("createdAt", row.get("created_at").toString());
        return result;
    }

    private Map<String, Object> enrollmentView(Map<String, Object> row) {
        Map<String, Object> result = new java.util.HashMap<>();
        result.put("enrollmentId", row.get("id").toString()); result.put("courseId", row.get("course_id").toString()); result.put("studentPersonId", row.get("student_person_id").toString());
        result.put("status", row.get("status")); result.put("enrolledAt", row.get("enrolled_at").toString());
        result.put("cancelledAt", row.get("cancelled_at") == null ? null : row.get("cancelled_at").toString()); return result;
    }

    private static LocalDate date(Object value) { try { return LocalDate.parse(text(value)); } catch (RuntimeException exception) { return null; } }
    private static long number(Object value, String field) { try { long number = Long.parseLong(value.toString()); if (number < 1) throw new NumberFormatException(); return number; } catch (RuntimeException exception) { fail(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "El campo " + field + " debe ser un número positivo."); return 0; } }
    private static String text(Object value) { return value instanceof String text ? text : ""; }
    private static void fail(HttpStatus status, String code, String message) { throw new ResponseStatusException(status, code + "|" + message); }
}
