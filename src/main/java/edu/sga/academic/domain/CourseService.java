package edu.sga.academic.domain;

import edu.sga.academic.domain.AcademicException.Kind;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Reglas de los cursos: docente elegible, cupo coherente y publicación solo en período activo. */
@Service
public class CourseService {
    private final CourseRepository courses;
    private final PeriodService periodService;
    private final EnrollmentRepository enrollments;
    private final PersonDirectory people;

    public CourseService(CourseRepository courses, PeriodService periodService, EnrollmentRepository enrollments,
            PersonDirectory people) {
        this.courses = courses;
        this.periodService = periodService;
        this.enrollments = enrollments;
        this.people = people;
    }

    public List<Course> list(Long periodId, String status, String search) {
        boolean known = status != null && AcademicValidation.COURSE_STATUSES.contains(status);
        return courses.listing(periodId, known ? status : null, search);
    }

    public Course get(long courseId) {
        return courses.findById(courseId)
                .orElseThrow(() -> new AcademicException(Kind.NOT_FOUND, "COURSE_NOT_FOUND",
                        "No se encontró el curso."));
    }

    public List<Course> taughtBy(long teacherPersonId) {
        return courses.taughtBy(teacherPersonId);
    }

    /** El curso que consulta un docente debe ser el suyo: nadie ve ni califica el de otro (RN-16). */
    public Course ownedBy(long courseId, long teacherPersonId) {
        Course course = get(courseId);
        if (!course.taughtBy(teacherPersonId)) {
            throw new AcademicException(Kind.FORBIDDEN, "COURSE_NOT_ASSIGNED",
                    "Solo el docente titular puede consultar y registrar notas.");
        }
        return course;
    }

    public Course create(Map<String, Object> body) {
        CourseDraft draft = AcademicValidation.courseDraft(body);
        periodService.get(draft.periodId());
        requireEligibleTeacher(draft.teacherPersonId());
        return get(courses.create(draft));
    }

    public Course update(long courseId, Map<String, Object> body) {
        CourseDraft draft = AcademicValidation.courseDraft(body);
        Course current = get(courseId);
        periodService.get(draft.periodId());
        requireEligibleTeacher(draft.teacherPersonId());
        if (current.periodId() != draft.periodId() && enrollments.countHistoryOf(courseId) > 0) {
            throw new AcademicException(Kind.CONFLICT, "COURSE_PERIOD_HAS_HISTORY",
                    "No se puede mover de período un curso que ya tiene historial de matrículas.");
        }
        if (draft.capacity() < enrollments.countActiveOf(courseId)) {
            throw new AcademicException(Kind.CONFLICT, "CAPACITY_BELOW_ENROLLMENT",
                    "El cupo no puede quedar por debajo de las matrículas confirmadas.");
        }
        if (!courses.update(courseId, draft)) {
            throw new AcademicException(Kind.NOT_FOUND, "COURSE_NOT_FOUND", "No se encontró el curso.");
        }
        return get(courseId);
    }

    public Course changeStatus(long courseId, Object rawStatus) {
        String status = AcademicValidation.courseStatus(rawStatus);
        Course course = get(courseId);
        if ("DISPONIBLE".equals(status) && !course.inActivePeriod()) {
            throw new AcademicException(Kind.CONFLICT, "PERIOD_NOT_ACTIVE",
                    "Activa el período antes de publicar sus cursos.");
        }
        courses.updateStatus(courseId, status);
        return get(courseId);
    }

    private void requireEligibleTeacher(Long teacherPersonId) {
        if (teacherPersonId == null) return;
        if (!people.person(teacherPersonId).activeTeacher()) {
            throw new AcademicException(Kind.UNPROCESSABLE, "TEACHER_NOT_ELIGIBLE", "Asigna un docente activo.");
        }
    }
}
