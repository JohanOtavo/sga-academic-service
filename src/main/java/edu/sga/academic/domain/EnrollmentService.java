package edu.sga.academic.domain;

import edu.sga.academic.domain.AcademicException.Kind;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.stereotype.Service;

/** Reglas de matrícula: curso disponible, estudiante elegible, sin repetir, con cupo y con tope. */
@Service
public class EnrollmentService {
    /** Tope de cursos simultáneos por estudiante y período (RN-08). */
    public static final int MAX_COURSES_PER_PERIOD = 7;

    private final EnrollmentRepository enrollments;
    private final CourseRepository courses;
    private final CourseService courseService;
    private final PersonDirectory people;
    private final IdempotencyStore idempotency;

    public EnrollmentService(EnrollmentRepository enrollments, CourseRepository courses, CourseService courseService,
            PersonDirectory people, IdempotencyStore idempotency) {
        this.enrollments = enrollments;
        this.courses = courses;
        this.courseService = courseService;
        this.people = people;
        this.idempotency = idempotency;
    }

    public List<Enrollment> ofCourse(long courseId) {
        courseService.get(courseId);
        return enrollments.byCourse(courseId);
    }

    /**
     * Matricula a un estudiante, o devuelve la respuesta ya emitida si la clave de idempotencia
     * se repite con los mismos datos: así un reintento por red no crea una segunda matrícula.
     */
    public Outcome enroll(long courseId, Object rawStudentId, String idempotencyKey, String requestHash) {
        long studentId = AcademicValidation.positive(rawStudentId, "studentPersonId");
        Optional<Map<String, Object>> replay = replayOf("enrollment:create", idempotencyKey, requestHash);
        if (replay.isPresent()) return new Outcome(null, replay.get(), true);

        courses.lockForEnrollment(courseId);
        Course course = courseService.get(courseId);
        if (!course.inActivePeriod() || !course.available()) {
            throw new AcademicException(Kind.CONFLICT, "COURSE_NOT_AVAILABLE",
                    "El curso debe estar disponible en un período activo.");
        }
        enrollments.lockStudent(studentId);
        if (!people.person(studentId).activeStudent()) {
            throw new AcademicException(Kind.UNPROCESSABLE, "STUDENT_NOT_ELIGIBLE",
                    "La persona debe ser un estudiante activo.");
        }
        if (enrollments.hasActiveEnrollment(courseId, studentId)) {
            throw new AcademicException(Kind.CONFLICT, "ENROLLMENT_EXISTS",
                    "El estudiante ya está matriculado en este curso.");
        }
        if (enrollments.countActiveInPeriod(course.periodId(), studentId) >= MAX_COURSES_PER_PERIOD) {
            throw new AcademicException(Kind.CONFLICT, "STUDENT_COURSE_LIMIT",
                    "El estudiante alcanzó el límite de siete cursos en el período.");
        }
        if (enrollments.countActiveOf(courseId) >= course.capacity()) {
            throw new AcademicException(Kind.CONFLICT, "COURSE_FULL", "El curso no tiene cupos disponibles.");
        }
        long id = enrollments.create(courseId, studentId);
        return new Outcome(enrollments.findById(id).orElseThrow(), null, false);
    }

    public Outcome cancel(long enrollmentId, String idempotencyKey, String requestHash) {
        Optional<Map<String, Object>> replay = replayOf("enrollment:cancel", idempotencyKey, requestHash);
        if (replay.isPresent()) return new Outcome(null, replay.get(), true);

        Enrollment enrollment = enrollments.findByIdForUpdate(enrollmentId)
                .orElseThrow(() -> new AcademicException(Kind.NOT_FOUND, "ENROLLMENT_NOT_FOUND",
                        "No se encontró la matrícula."));
        if (!enrollment.activa()) {
            throw new AcademicException(Kind.CONFLICT, "ENROLLMENT_ALREADY_CANCELLED",
                    "La matrícula ya fue cancelada.");
        }
        enrollments.cancel(enrollmentId);
        return new Outcome(enrollments.findById(enrollmentId).orElseThrow(), null, false);
    }

    /** Guarda la respuesta para que el mismo reintento la reciba en vez de repetir la operación. */
    public void remember(String operation, String key, String requestHash, int status, Map<String, Object> body) {
        idempotency.store(operation, key, requestHash, status, body);
    }

    private Optional<Map<String, Object>> replayOf(String operation, String key, String requestHash) {
        if (!IdempotencyKeys.isValidKey(key)) {
            throw new AcademicException(Kind.VALIDATION, "IDEMPOTENCY_KEY_REQUIRED",
                    "Incluye una clave de idempotencia válida para esta operación.");
        }
        idempotency.lock(operation, key);
        Optional<IdempotencyStore.StoredResponse> stored = idempotency.find(operation, key);
        if (stored.isEmpty()) return Optional.empty();
        if (!requestHash.equals(stored.get().requestHash())) {
            throw new AcademicException(Kind.CONFLICT, "IDEMPOTENCY_KEY_REUSED",
                    "La clave ya fue usada con otros datos.");
        }
        return Optional.of(stored.get().body());
    }

    /**
     * Resultado de una operación de matrícula: la matrícula recién escrita, o el cuerpo que ya se
     * había devuelto para esa clave. {@code replayed} dice cuál de los dos trae.
     */
    public record Outcome(Enrollment enrollment, Map<String, Object> replayedBody, boolean replayed) {}
}
