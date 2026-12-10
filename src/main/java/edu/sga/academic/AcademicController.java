package edu.sga.academic;

import java.time.LocalDate;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import jakarta.servlet.http.HttpServletRequest;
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
import org.springframework.web.bind.annotation.RequestHeader;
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
    private final HttpServletRequest request;

    public AcademicController(JdbcTemplate jdbc, HttpServletRequest request) { this.jdbc = jdbc; this.request = request; }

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
        Map<String,Object> currentPeriod=period(periodId);
        jdbc.execute("SELECT pg_advisory_xact_lock(761902)");
        Integer activePeriods = jdbc.queryForObject("SELECT count(*) FROM academic_period WHERE status='ACTIVO' AND id<>?", Integer.class, periodId);
        if ("ACTIVO".equals(status) && activePeriods != null && activePeriods > 0) fail(HttpStatus.CONFLICT, "ACTIVE_PERIOD_EXISTS", "Cierra el período activo antes de activar otro.");
        if ("CERRADO".equals(status) && !"CERRADO".equals(currentPeriod.get("status"))) closePeriod(periodId);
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
    public ResponseEntity<Map<String, Object>> enroll(@PathVariable long courseId, @RequestBody Map<String, Object> body,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        long studentId = number(body.get("studentPersonId"), "studentPersonId");
        String operation = "enrollment:create";
        String requestHash = IdempotencyKeys.requestHash(operation, Long.toString(courseId), Long.toString(studentId));
        IdempotentResponse replay = acquireIdempotency(operation, idempotencyKey, requestHash);
        if (replay != null) return ResponseEntity.status(replay.status()).body(replay.body());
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
        Map<String,Object> result = enrollmentView(jdbc.queryForMap("SELECT * FROM enrollment WHERE id=?", id));
        storeIdempotency(operation, idempotencyKey, requestHash, HttpStatus.CREATED.value(), result);
        return ResponseEntity.status(HttpStatus.CREATED).body(result);
    }

    @PatchMapping("/enrollments/{enrollmentId}/cancel")
    @Transactional
    public ResponseEntity<Map<String, Object>> cancel(@PathVariable long enrollmentId,
            @RequestHeader("Idempotency-Key") String idempotencyKey) {
        String operation = "enrollment:cancel";
        String requestHash = IdempotencyKeys.requestHash(operation, Long.toString(enrollmentId));
        IdempotentResponse replay = acquireIdempotency(operation, idempotencyKey, requestHash);
        if (replay != null) return ResponseEntity.status(replay.status()).body(replay.body());
        Map<String, Object> enrollment;
        try { enrollment = jdbc.queryForMap("SELECT * FROM enrollment WHERE id=? FOR UPDATE", enrollmentId); }
        catch (org.springframework.dao.EmptyResultDataAccessException exception) { fail(HttpStatus.NOT_FOUND, "ENROLLMENT_NOT_FOUND", "No se encontró la matrícula."); return ResponseEntity.notFound().build(); }
        if (!"ACTIVA".equals(enrollment.get("status"))) fail(HttpStatus.CONFLICT, "ENROLLMENT_ALREADY_CANCELLED", "La matrícula ya fue cancelada.");
        jdbc.update("UPDATE enrollment SET status='CANCELADA',cancelled_at=now() WHERE id=?", enrollmentId);
        Map<String,Object> result = enrollmentView(jdbc.queryForMap("SELECT * FROM enrollment WHERE id=?", enrollmentId));
        storeIdempotency(operation, idempotencyKey, requestHash, HttpStatus.OK.value(), result);
        return ResponseEntity.ok(result);
    }

    @GetMapping("/courses/{courseId}/cuts")
    public Map<String, Object> getCuts(@PathVariable long courseId) {
        course(courseId);
        Integer grades = jdbc.queryForObject("SELECT count(*) FROM academic_grade g JOIN grading_cut c ON c.id=g.cut_id WHERE c.course_id=?", Integer.class, courseId);
        int count = grades == null ? 0 : grades;
        return Map.of("items", cutRows(courseId), "gradeCount", count, "canEdit", count == 0);
    }

    @PatchMapping("/courses/{courseId}/cuts")
    @Transactional
    public Map<String, Object> setCuts(@PathVariable long courseId, @RequestBody Map<String, Object> body) {
        requireRole("ADMINISTRADOR"); course(courseId);
        Integer existing = jdbc.queryForObject("SELECT count(*) FROM academic_grade g JOIN grading_cut c ON c.id=g.cut_id WHERE c.course_id=?", Integer.class, courseId);
        if (existing != null && existing > 0) fail(HttpStatus.CONFLICT, "GRADES_ALREADY_RECORDED", "No se pueden cambiar los cortes cuando ya hay notas registradas.");
        Object raw = body.get("items");
        if (!(raw instanceof List<?>)) fail(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Define entre uno y diez cortes.");
        List<?> items=(List<?>)raw;
        if(items.isEmpty()||items.size()>10) fail(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Define entre uno y diez cortes.");
        List<Map<String,Object>> normalized = new ArrayList<>(); BigDecimal total = BigDecimal.ZERO; int index = 0;
        for (Object item : items) {
            if (!(item instanceof Map<?,?>)) fail(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "La definición de cortes no es válida.");
            Map<?,?> cutInput=(Map<?,?>)item;
            BigDecimal weight = decimal(cutInput.get("weight")); String description = text(cutInput.get("description")).trim();
            if (weight == null || weight.signum() <= 0 || weight.compareTo(new BigDecimal("100")) > 0 || weight.scale() > 2 || description.isBlank() || description.length() > 60) fail(HttpStatus.BAD_REQUEST, "VALIDATION_ERROR", "Cada corte requiere descripción y porcentaje válido.");
            total = total.add(weight); normalized.add(Map.of("number", ++index, "weight", weight, "description", description));
        }
        if (total.compareTo(new BigDecimal("100")) != 0) fail(HttpStatus.BAD_REQUEST, "CUT_WEIGHTS_INVALID", "Los porcentajes de los cortes deben sumar exactamente 100%.");
        jdbc.update("DELETE FROM grading_cut WHERE course_id=?", courseId);
        for (Map<String,Object> cut : normalized) jdbc.update("INSERT INTO grading_cut(course_id,number,weight,description) VALUES(?,?,?,?)", courseId, cut.get("number"), cut.get("weight"), cut.get("description"));
        return Map.of("items", cutRows(courseId));
    }

    @GetMapping("/teacher/courses")
    public Map<String,Object> teacherCourses() {
        requireRole("DOCENTE"); long teacherId=authorizedPerson();
        List<Map<String,Object>> rows=jdbc.queryForList("SELECT c.*,p.code period_code,p.name period_name,p.status period_status,(SELECT count(*) FROM enrollment e WHERE e.course_id=c.id AND e.status='ACTIVA') enrolled FROM academic_course c JOIN academic_period p ON p.id=c.period_id WHERE c.teacher_person_id=? ORDER BY p.start_date DESC,c.code",teacherId);
        return Map.of("items",rows.stream().map(this::courseView).toList());
    }

    @GetMapping("/teacher/courses/{courseId}/gradebook")
    public Map<String,Object> gradebook(@PathVariable long courseId) {
        requireRole("DOCENTE"); teacherCourse(courseId,authorizedPerson());
        List<Map<String,Object>> cuts=cutRows(courseId);
        List<Map<String,Object>> rows=jdbc.queryForList("SELECT e.id enrollment_id,e.student_person_id,e.status FROM enrollment e WHERE e.course_id=? AND e.status='ACTIVA' ORDER BY e.student_person_id",courseId);
        Map<String,String> names=personNames(rows.stream().map(r->r.get("student_person_id").toString()).toList());
        List<Long> enrollmentIds=rows.stream().map(r->((Number)r.get("enrollment_id")).longValue()).toList();
        Map<Long,List<Map<String,Object>>> gradesByEnrollment=gradeViews(enrollmentIds);
        List<Map<String,Object>> students=new ArrayList<>();
        for(Map<String,Object> row:rows){ long eid=((Number)row.get("enrollment_id")).longValue(); Map<String,Object> item=new HashMap<>(); item.put("enrollmentId",Long.toString(eid)); item.put("studentPersonId",row.get("student_person_id").toString()); item.put("studentName",names.getOrDefault(row.get("student_person_id").toString(),"Estudiante")); item.put("grades",gradesByEnrollment.getOrDefault(eid,List.of())); students.add(item); }
        return Map.of("course",courseView(course(courseId)),"cuts",cuts,"students",students);
    }

    @PatchMapping("/teacher/courses/{courseId}/grades")
    @Transactional
    public Map<String,Object> saveGrades(@PathVariable long courseId,@RequestBody Map<String,Object> body) {
        requireRole("DOCENTE"); long actor=authorizedPerson(); Map<String,Object> course=teacherCourse(courseId,actor);
        if(!"ACTIVO".equals(course.get("period_status"))) fail(HttpStatus.CONFLICT,"PERIOD_NOT_ACTIVE","El período no está activo; las notas son de solo lectura.");
        Object raw=body.get("items"); if(!(raw instanceof List<?>)) fail(HttpStatus.BAD_REQUEST,"VALIDATION_ERROR","Incluye notas válidas para guardar."); List<?> items=(List<?>)raw; if(items.isEmpty()||items.size()>500) fail(HttpStatus.BAD_REQUEST,"VALIDATION_ERROR","Incluye notas válidas para guardar.");
        Set<String> unique=new HashSet<>(); List<Map<String,Object>> normalized=new ArrayList<>();
        for(Object value:items){ if(!(value instanceof Map<?,?>)) fail(HttpStatus.BAD_REQUEST,"VALIDATION_ERROR","La lista de notas no es válida."); Map<?,?> item=(Map<?,?>)value;
            long enrollmentId=number(item.get("enrollmentId"),"enrollmentId"),cutId=number(item.get("cutId"),"cutId"); BigDecimal score=decimal(item.get("value"));
            if(score==null||score.scale()>1||score.compareTo(BigDecimal.ZERO)<0||score.compareTo(new BigDecimal("5.0"))>0) fail(HttpStatus.BAD_REQUEST,"GRADE_OUT_OF_RANGE","La nota debe estar entre 0.0 y 5.0 con un decimal.");
            String pair=enrollmentId+":"+cutId; if(!unique.add(pair)) fail(HttpStatus.BAD_REQUEST,"DUPLICATE_GRADE","Hay notas duplicadas en el envío.");
            Integer valid=jdbc.queryForObject("SELECT count(*) FROM enrollment e JOIN grading_cut c ON c.course_id=e.course_id WHERE e.id=? AND e.course_id=? AND e.status='ACTIVA' AND c.id=?",Integer.class,enrollmentId,courseId,cutId);
            if(valid==null||valid!=1) fail(HttpStatus.UNPROCESSABLE_ENTITY,"GRADE_TARGET_INVALID","La matrícula o corte no corresponde a este curso activo.");
            normalized.add(Map.of("enrollmentId",enrollmentId,"cutId",cutId,"value",score.setScale(1,RoundingMode.UNNECESSARY)));
        }
        for(Map<String,Object> item:normalized){ long enrollmentId=(Long)item.get("enrollmentId"),cutId=(Long)item.get("cutId"); BigDecimal score=(BigDecimal)item.get("value");
            List<Map<String,Object>> found=jdbc.queryForList("SELECT id,value FROM academic_grade WHERE enrollment_id=? AND cut_id=? FOR UPDATE",enrollmentId,cutId);
            if(found.isEmpty()){ Long gradeId=jdbc.queryForObject("INSERT INTO academic_grade(enrollment_id,cut_id,value,recorded_by_person_id) VALUES(?,?,?,?) RETURNING id",Long.class,enrollmentId,cutId,score,actor); jdbc.update("INSERT INTO grade_audit(grade_id,new_value,operation,actor_person_id) VALUES(?,?,'REGISTRO',?)",gradeId,score,actor); }
            else { Map<String,Object> old=found.get(0); BigDecimal oldValue=(BigDecimal)old.get("value"); if(oldValue.compareTo(score)!=0){ long gradeId=((Number)old.get("id")).longValue(); jdbc.update("UPDATE academic_grade SET value=?,status='CORREGIDA',modified_at=now() WHERE id=?",score,gradeId); jdbc.update("INSERT INTO grade_audit(grade_id,old_value,new_value,operation,actor_person_id) VALUES(?,?,?,'CORRECCION',?)",gradeId,oldValue,score,actor); } }
        }
        return gradebook(courseId);
    }

    @GetMapping("/student/courses")
    public Map<String,Object> studentCourses(){ requireRole("ESTUDIANTE"); return studentResults(authorizedPerson()); }

    @GetMapping("/student/grades")
    public Map<String,Object> studentGrades(){ requireRole("ESTUDIANTE"); return studentResults(authorizedPerson()); }

    private List<Map<String,Object>> cutRows(long courseId) {
        return jdbc.queryForList("SELECT id,number,weight,description FROM grading_cut WHERE course_id=? ORDER BY number",courseId).stream().map(row->{ Map<String,Object> item=new HashMap<>(); item.put("cutId",row.get("id").toString()); item.put("number",row.get("number")); item.put("weight",row.get("weight")); item.put("description",row.get("description")); return item; }).toList();
    }

    private Map<String,Object> teacherCourse(long courseId,long teacherId) {
        Map<String,Object> row=course(courseId); if(row.get("teacher_person_id")==null||Long.parseLong(row.get("teacher_person_id").toString())!=teacherId) fail(HttpStatus.FORBIDDEN,"COURSE_NOT_ASSIGNED","Solo el docente titular puede consultar y registrar notas."); return row;
    }

    private Map<Long,List<Map<String,Object>>> gradeViews(List<Long> enrollmentIds) {
        Map<Long,List<Map<String,Object>>> result=new HashMap<>();
        for(Long enrollmentId:enrollmentIds) result.put(enrollmentId,new ArrayList<>());
        if(enrollmentIds.isEmpty()) return result;
        String placeholders=String.join(",",java.util.Collections.nCopies(enrollmentIds.size(),"?"));
        String sql="SELECT e.id enrollment_id,c.id cut_id,c.number,c.weight,c.description,g.value,g.status "
                +"FROM enrollment e JOIN grading_cut c ON c.course_id=e.course_id "
                +"LEFT JOIN academic_grade g ON g.cut_id=c.id AND g.enrollment_id=e.id "
                +"WHERE e.id IN ("+placeholders+") ORDER BY e.id,c.number";
        for(Map<String,Object> row:jdbc.queryForList(sql,enrollmentIds.toArray())) {
            long enrollmentId=((Number)row.get("enrollment_id")).longValue();
            Map<String,Object> item=new HashMap<>();
            item.put("cutId",row.get("cut_id").toString()); item.put("number",row.get("number"));
            item.put("weight",row.get("weight")); item.put("description",row.get("description"));
            item.put("value",row.get("value")==null?null:((BigDecimal)row.get("value")).setScale(1).toPlainString());
            item.put("status",row.get("status")==null?"PENDIENTE":row.get("status"));
            result.get(enrollmentId).add(item);
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private Map<String,String> personNames(List<String> ids) {
        Map<String,String> result=new HashMap<>();
        if(ids.isEmpty()) return result;
        String url=System.getenv().getOrDefault("PEOPLE_SERVICE_URL","http://people-service:3000");
        String token=System.getenv().getOrDefault("SERVICE_API_TOKEN","");
        try {
            for(int start=0;start<ids.size();start+=100) {
                List<String> batch=ids.subList(start,Math.min(start+100,ids.size()));
                Map<String,Object> response=ServiceHttpClient.create(url).get()
                        .uri(builder->builder.path("/v1/people/internal/batch")
                                .queryParam("personIds",String.join(",",batch)).build())
                        .header("X-SGA-Service-Token",token).retrieve().body(Map.class);
                if(response!=null&&response.get("items") instanceof List<?> items) {
                    for(Object value:items) if(value instanceof Map<?,?> row) {
                        result.put(row.get("personId").toString(),text(row.get("firstNames"))+" "+text(row.get("lastNames")));
                    }
                }
            }
            return result;
        } catch(RestClientException exception) {
            fail(HttpStatus.SERVICE_UNAVAILABLE,"PEOPLE_SERVICE_UNAVAILABLE","No fue posible cargar los nombres de la lista.");
            return result;
        }
    }

    private Map<String,Object> studentResults(long studentId) {
        List<Map<String,Object>> rows=jdbc.queryForList("SELECT e.id enrollment_id,e.status enrollment_status,e.final_grade,e.approved,c.id course_id,c.code,c.name,c.credits,p.id period_id,p.code period_code,p.name period_name,p.status period_status FROM enrollment e JOIN academic_course c ON c.id=e.course_id JOIN academic_period p ON p.id=c.period_id WHERE e.student_person_id=? ORDER BY p.start_date DESC,c.code",studentId);
        List<Long> enrollmentIds=rows.stream().map(r->((Number)r.get("enrollment_id")).longValue()).toList();
        Map<Long,List<Map<String,Object>>> gradesByEnrollment=gradeViews(enrollmentIds);
        List<Map<String,Object>> courses=new ArrayList<>(); Map<Long,BigDecimal> totals=new LinkedHashMap<>(); Map<Long,Integer> creditTotals=new HashMap<>(); Map<Long,Map<String,Object>> periods=new HashMap<>();
        for(Map<String,Object> row:rows){ long eid=((Number)row.get("enrollment_id")).longValue(); List<Map<String,Object>> grades=gradesByEnrollment.getOrDefault(eid,List.of()); BigDecimal contribution=BigDecimal.ZERO; boolean complete=!grades.isEmpty();
            for(Map<String,Object> grade:grades){ if(grade.get("value")==null){complete=false;continue;} BigDecimal val=new BigDecimal(grade.get("value").toString()); BigDecimal weight=new BigDecimal(grade.get("weight").toString()); contribution=contribution.add(val.multiply(weight).divide(new BigDecimal("100"),4,RoundingMode.HALF_UP)); }
            contribution=contribution.setScale(1,RoundingMode.HALF_UP); Map<String,Object> item=new HashMap<>(); item.put("enrollmentId",Long.toString(eid));item.put("courseId",row.get("course_id").toString());item.put("courseCode",row.get("code"));item.put("courseName",row.get("name"));item.put("credits",row.get("credits"));item.put("periodCode",row.get("period_code"));item.put("periodName",row.get("period_name"));item.put("periodStatus",row.get("period_status"));item.put("status",row.get("enrollment_status"));item.put("grades",grades);item.put("weightedContribution",contribution.toPlainString());item.put("finalGrade",row.get("final_grade")==null?null:row.get("final_grade").toString());item.put("approved",row.get("approved"));item.put("complete",complete);courses.add(item);
            if(complete){ long pid=((Number)row.get("period_id")).longValue(); int c=((Number)row.get("credits")).intValue(); totals.merge(pid,contribution.multiply(BigDecimal.valueOf(c)),BigDecimal::add); creditTotals.merge(pid,c,Integer::sum); Map<String,Object> info=new HashMap<>(); info.put("periodId",Long.toString(pid));info.put("periodCode",row.get("period_code"));info.put("periodName",row.get("period_name"));info.put("status",row.get("period_status"));periods.put(pid,info); }
        }
        List<Map<String,Object>> averages=new ArrayList<>(); for(Long pid:totals.keySet()){Map<String,Object> avg=new HashMap<>(periods.get(pid)); avg.put("average",totals.get(pid).divide(BigDecimal.valueOf(creditTotals.get(pid)),1,RoundingMode.HALF_UP).toPlainString()); averages.add(avg);}
        String activeAverage=averages.stream().filter(a->"ACTIVO".equals(a.get("status"))).map(a->a.get("average").toString()).findFirst().orElse(averages.isEmpty()?null:averages.get(0).get("average").toString());
        Map<String,Object> result=new HashMap<>(); result.put("items",courses); result.put("periodAverages",averages); result.put("periodAverage",activeAverage); return result;
    }

    private void closePeriod(long periodId) {
        jdbc.execute("SELECT pg_advisory_xact_lock(761902)");
        Integer missing=jdbc.queryForObject("SELECT count(*) FROM enrollment e JOIN academic_course c ON c.id=e.course_id WHERE c.period_id=? AND e.status='ACTIVA' AND (NOT EXISTS(SELECT 1 FROM grading_cut gc WHERE gc.course_id=c.id) OR (SELECT count(*) FROM grading_cut gc WHERE gc.course_id=c.id)<>(SELECT count(*) FROM academic_grade g JOIN grading_cut gc ON gc.id=g.cut_id WHERE g.enrollment_id=e.id))",Integer.class,periodId);
        if(missing!=null&&missing>0) fail(HttpStatus.CONFLICT,"GRADES_INCOMPLETE","No se puede cerrar: hay matrículas activas con cortes o notas pendientes.");
        jdbc.update("UPDATE enrollment e SET final_grade=tot.grade,approved=tot.grade>=3.0,status='FINALIZADA' FROM (SELECT e2.id,round(sum(g.value*gc.weight)/100.0,1) grade FROM enrollment e2 JOIN academic_course c ON c.id=e2.course_id JOIN grading_cut gc ON gc.course_id=c.id JOIN academic_grade g ON g.cut_id=gc.id AND g.enrollment_id=e2.id WHERE c.period_id=? AND e2.status='ACTIVA' GROUP BY e2.id) tot WHERE e.id=tot.id",periodId);
    }

    private void requireRole(String role) { if(!role.equals(request.getHeader("X-SGA-Authorized-Role"))) fail(HttpStatus.FORBIDDEN,"ROLE_REQUIRED","No tienes permiso para esta operación."); }
    private long authorizedPerson() { try { return Long.parseLong(request.getHeader("X-SGA-Authorized-Person")); } catch(RuntimeException e){ fail(HttpStatus.UNAUTHORIZED,"SESSION_REQUIRED","La sesión no identifica una persona válida."); return 0; } }
    private static BigDecimal decimal(Object value) { try { return value==null?null:new BigDecimal(value.toString()); } catch(RuntimeException e){ return null; } }

    private IdempotentResponse acquireIdempotency(String operation, String key, String requestHash) {
        if (!IdempotencyKeys.isValidKey(key)) {
            fail(HttpStatus.BAD_REQUEST, "IDEMPOTENCY_KEY_REQUIRED", "Incluye una clave de idempotencia válida para esta operación.");
        }
        jdbc.execute("SELECT pg_advisory_xact_lock(hashtextextended('" + operation + ":" + key + "', 981241))");
        Map<String,Object> stored;
        try {
            stored = jdbc.queryForMap("""
                    SELECT request_hash,response_status,response_body->>'enrollmentId' AS enrollment_id,
                        response_body->>'courseId' AS course_id,response_body->>'studentPersonId' AS student_person_id,
                        response_body->>'status' AS enrollment_status,response_body->>'enrolledAt' AS enrolled_at,
                        response_body->>'cancelledAt' AS cancelled_at
                    FROM idempotency_request WHERE operation=? AND idempotency_key=?
                    """, operation, key);
        } catch (org.springframework.dao.EmptyResultDataAccessException ignored) {
            return null;
        }
        if (!requestHash.equals(stored.get("request_hash").toString().trim())) {
            fail(HttpStatus.CONFLICT, "IDEMPOTENCY_KEY_REUSED", "La clave ya fue usada con otros datos.");
        }
        Map<String,Object> body = new HashMap<>();
        body.put("enrollmentId", stored.get("enrollment_id")); body.put("courseId", stored.get("course_id"));
        body.put("studentPersonId", stored.get("student_person_id")); body.put("status", stored.get("enrollment_status"));
        body.put("enrolledAt", stored.get("enrolled_at")); body.put("cancelledAt", stored.get("cancelled_at"));
        return new IdempotentResponse(((Number) stored.get("response_status")).intValue(), body);
    }

    private void storeIdempotency(String operation, String key, String requestHash, int status, Map<String,Object> body) {
        jdbc.update("""
                INSERT INTO idempotency_request(operation,idempotency_key,request_hash,response_status,response_body)
                VALUES(?,?,?,?,jsonb_build_object('enrollmentId',?::text,'courseId',?::text,'studentPersonId',?::text,'status',?::text,'enrolledAt',?::text,'cancelledAt',?::text))
                """, operation, key, requestHash, status, body.get("enrollmentId"), body.get("courseId"),
                body.get("studentPersonId"), body.get("status"), body.get("enrolledAt"), body.get("cancelledAt"));
    }

    private record IdempotentResponse(int status, Map<String,Object> body) {}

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
            Map<String, Object> result = ServiceHttpClient.create(url).get().uri("/v1/people/{id}", id)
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
