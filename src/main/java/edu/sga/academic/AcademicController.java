package edu.sga.academic;

import edu.sga.academic.domain.CourseService;
import edu.sga.academic.domain.Enrollment;
import edu.sga.academic.domain.EnrollmentService;
import edu.sga.academic.domain.GradingService;
import edu.sga.academic.domain.IdempotencyKeys;
import edu.sga.academic.domain.PeriodService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Capa de presentación del servicio académico.
 *
 * <p>Traduce HTTP a llamadas de negocio y de vuelta. Las reglas viven en
 * {@code edu.sga.academic.domain} y el SQL en {@code edu.sga.academic.data}, de modo que cada
 * regla se prueba sin levantar un servidor (ADR-005, RNF-26).
 */
@RestController
@RequestMapping("/v1/academic")
public class AcademicController {
    private static final String ENROLL = "enrollment:create";
    private static final String CANCEL = "enrollment:cancel";

    private final PeriodService periods;
    private final CourseService courses;
    private final EnrollmentService enrollments;
    private final GradingService grading;
    private final RequestSecurity security;

    public AcademicController(PeriodService periods, CourseService courses, EnrollmentService enrollments,
            GradingService grading, RequestSecurity security) {
        this.periods = periods;
        this.courses = courses;
        this.enrollments = enrollments;
        this.grading = grading;
        this.security = security;
    }

    @GetMapping("/periods")
    public Map<String, Object> listPeriods(@RequestParam(required = false) String status) {
        return Map.of("items", periods.list(status).stream().map(AcademicViews::period).toList());
    }

    @PostMapping("/periods")
    @Transactional
    public ResponseEntity<Map<String, Object>> createPeriod(@RequestBody Map<String, Object> body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(AcademicViews.period(periods.create(body)));
    }

    @PatchMapping("/periods/{periodId}")
    @Transactional
    public Map<String, Object> updatePeriod(@PathVariable long periodId, @RequestBody Map<String, Object> body) {
        return AcademicViews.period(periods.update(periodId, body));
    }

    @PatchMapping("/periods/{periodId}/status")
    @Transactional
    public Map<String, Object> updatePeriodStatus(@PathVariable long periodId,
            @RequestBody Map<String, Object> body) {
        return AcademicViews.period(periods.changeStatus(periodId, body.get("status")));
    }

    @GetMapping("/courses")
    public Map<String, Object> listCourses(@RequestParam(required = false) Long periodId,
            @RequestParam(required = false) String status, @RequestParam(required = false) String search) {
        return Map.of("items", courses.list(periodId, status, search).stream().map(AcademicViews::course).toList());
    }

    @PostMapping("/courses")
    @Transactional
    public ResponseEntity<Map<String, Object>> createCourse(@RequestBody Map<String, Object> body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(AcademicViews.course(courses.create(body)));
    }

    @PatchMapping("/courses/{courseId}")
    @Transactional
    public Map<String, Object> updateCourse(@PathVariable long courseId, @RequestBody Map<String, Object> body) {
        return AcademicViews.course(courses.update(courseId, body));
    }

    @PatchMapping("/courses/{courseId}/status")
    @Transactional
    public Map<String, Object> updateCourseStatus(@PathVariable long courseId,
            @RequestBody Map<String, Object> body) {
        return AcademicViews.course(courses.changeStatus(courseId, body.get("status")));
    }

    @GetMapping("/courses/{courseId}/enrollments")
    public Map<String, Object> listEnrollments(@PathVariable long courseId) {
        return Map.of("items",
                enrollments.ofCourse(courseId).stream().map(AcademicViews::enrollment).toList());
    }

    @PostMapping("/courses/{courseId}/enrollments")
    @Transactional
    public ResponseEntity<Map<String, Object>> enroll(@PathVariable long courseId,
            @RequestBody Map<String, Object> body,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        Object studentId = body.get("studentPersonId");
        String hash = IdempotencyKeys.requestHash(ENROLL, Long.toString(courseId), String.valueOf(studentId));
        EnrollmentService.Outcome outcome = enrollments.enroll(courseId, studentId, idempotencyKey, hash);
        if (outcome.replayed()) {
            return ResponseEntity.status(HttpStatus.CREATED).body(outcome.replayedBody());
        }
        Map<String, Object> result = AcademicViews.enrollment(outcome.enrollment());
        enrollments.remember(ENROLL, idempotencyKey, hash, HttpStatus.CREATED.value(), result);
        return ResponseEntity.status(HttpStatus.CREATED).body(result);
    }

    @PatchMapping("/enrollments/{enrollmentId}/cancel")
    @Transactional
    public ResponseEntity<Map<String, Object>> cancel(@PathVariable long enrollmentId,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey) {
        String hash = IdempotencyKeys.requestHash(CANCEL, Long.toString(enrollmentId));
        EnrollmentService.Outcome outcome = enrollments.cancel(enrollmentId, idempotencyKey, hash);
        if (outcome.replayed()) return ResponseEntity.ok(outcome.replayedBody());
        Enrollment cancelled = outcome.enrollment();
        Map<String, Object> result = AcademicViews.enrollment(cancelled);
        enrollments.remember(CANCEL, idempotencyKey, hash, HttpStatus.OK.value(), result);
        return ResponseEntity.ok(result);
    }

    @GetMapping("/courses/{courseId}/cuts")
    public Map<String, Object> listCuts(@PathVariable long courseId) {
        GradingService.CutSheet sheet = grading.cutsOf(courseId);
        return Map.of("items", AcademicViews.cuts(sheet.cuts()), "gradeCount", sheet.gradeCount(),
                "canEdit", sheet.editable());
    }

    @PatchMapping("/courses/{courseId}/cuts")
    @Transactional
    public Map<String, Object> setCuts(@PathVariable long courseId, @RequestBody Map<String, Object> body,
            HttpServletRequest request) {
        security.requireRole(request, "ADMINISTRADOR");
        return Map.of("items", AcademicViews.cuts(grading.replaceCuts(courseId, body.get("items")).cuts()));
    }

    @GetMapping("/teacher/courses")
    public Map<String, Object> teacherCourses(HttpServletRequest request) {
        security.requireRole(request, "DOCENTE");
        return Map.of("items", courses.taughtBy(security.authorizedPerson(request)).stream()
                .map(AcademicViews::course).toList());
    }

    @GetMapping("/teacher/courses/{courseId}/gradebook")
    public Map<String, Object> gradebook(@PathVariable long courseId, HttpServletRequest request) {
        security.requireRole(request, "DOCENTE");
        return AcademicViews.gradebook(grading.gradebook(courseId, security.authorizedPerson(request)));
    }

    @PatchMapping("/teacher/courses/{courseId}/grades")
    @Transactional
    public Map<String, Object> saveGrades(@PathVariable long courseId, @RequestBody Map<String, Object> body,
            HttpServletRequest request) {
        security.requireRole(request, "DOCENTE");
        return AcademicViews.gradebook(
                grading.saveGrades(courseId, security.authorizedPerson(request), body.get("items")));
    }

    @GetMapping("/student/courses")
    public Map<String, Object> studentCourses(HttpServletRequest request) {
        return studentReport(request);
    }

    @GetMapping("/student/grades")
    public Map<String, Object> studentGrades(HttpServletRequest request) {
        return studentReport(request);
    }

    private Map<String, Object> studentReport(HttpServletRequest request) {
        security.requireRole(request, "ESTUDIANTE");
        return AcademicViews.studentReport(grading.studentReport(security.authorizedPerson(request)));
    }
}
