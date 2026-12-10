package edu.sga.academic.domain;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Monta el dominio completo sobre dobles en memoria, con los enlaces ya resueltos. */
public class AcademicFixture {
    public final InMemoryPeriodRepository periods = new InMemoryPeriodRepository();
    public final InMemoryCourseRepository courses;
    public final InMemoryEnrollmentRepository enrollments;
    public final InMemoryGradingRepository grades;
    public final InMemoryIdempotencyStore idempotency = new InMemoryIdempotencyStore();
    public final StubPersonDirectory people = new StubPersonDirectory();

    public final PeriodService periodService;
    public final CourseService courseService;
    public final EnrollmentService enrollmentService;
    public final GradingService gradingService;

    public AcademicFixture() {
        courses = new InMemoryCourseRepository(() -> periods);
        InMemoryEnrollmentRepository[] enrollmentHolder = new InMemoryEnrollmentRepository[1];
        InMemoryGradingRepository[] gradingHolder = new InMemoryGradingRepository[1];
        enrollments = new InMemoryEnrollmentRepository(() -> courses, () -> gradingHolder[0]);
        enrollmentHolder[0] = enrollments;
        grades = new InMemoryGradingRepository(() -> enrollmentHolder[0]);
        gradingHolder[0] = grades;
        courses.enrolledOf = courseId -> enrollments.countActiveOf(courseId);

        periodService = new PeriodService(periods, enrollments);
        courseService = new CourseService(courses, periodService, enrollments, people);
        enrollmentService = new EnrollmentService(enrollments, courses, courseService, people, idempotency);
        gradingService = new GradingService(grades, enrollments, courseService, people);
    }

    public static Map<String, Object> periodBody(String code, String start, String end) {
        Map<String, Object> body = new HashMap<>();
        body.put("code", code);
        body.put("name", "Período " + code);
        body.put("startDate", start);
        body.put("endDate", end);
        return body;
    }

    public static Map<String, Object> courseBody(long periodId, Long teacherId, String code, int credits,
            int capacity) {
        Map<String, Object> body = new HashMap<>();
        body.put("periodId", Long.toString(periodId));
        body.put("teacherPersonId", teacherId == null ? null : Long.toString(teacherId));
        body.put("code", code);
        body.put("name", "Curso " + code);
        body.put("credits", Integer.toString(credits));
        body.put("capacity", Integer.toString(capacity));
        return body;
    }

    public static List<Map<String, Object>> cutItems(Object... weightsAndNames) {
        List<Map<String, Object>> items = new java.util.ArrayList<>();
        for (int index = 0; index < weightsAndNames.length; index += 2) {
            items.add(Map.of("weight", weightsAndNames[index], "description", weightsAndNames[index + 1]));
        }
        return items;
    }

    /** Captura el fallo de una regla para poder afirmar sobre su clase y su código. */
    public static AcademicException capture(Runnable action) {
        try {
            action.run();
        } catch (AcademicException exception) {
            return exception;
        }
        throw new AssertionError("Se esperaba un AcademicException y no se lanzo ninguno.");
    }
}
