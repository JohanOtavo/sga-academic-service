package edu.sga.academic.domain;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/** Matrículas en memoria, incluidos el cierre de período y el cálculo de la nota definitiva. */
public class InMemoryEnrollmentRepository implements EnrollmentRepository {
    private final Map<Long, Enrollment> enrollments = new LinkedHashMap<>();
    private final Supplier<InMemoryCourseRepository> courses;
    private final Supplier<InMemoryGradingRepository> grading;
    public final List<Long> studentLocks = new ArrayList<>();
    public int finalizations;
    private long sequence;

    public InMemoryEnrollmentRepository(Supplier<InMemoryCourseRepository> courses,
            Supplier<InMemoryGradingRepository> grading) {
        this.courses = courses;
        this.grading = grading;
    }

    @Override
    public Optional<Enrollment> findById(long enrollmentId) {
        return Optional.ofNullable(enrollments.get(enrollmentId));
    }

    @Override
    public Optional<Enrollment> findByIdForUpdate(long enrollmentId) { return findById(enrollmentId); }

    @Override
    public List<Enrollment> byCourse(long courseId) {
        return enrollments.values().stream().filter(e -> e.courseId() == courseId).toList();
    }

    @Override
    public List<Enrollment> activeByCourse(long courseId) {
        return byCourse(courseId).stream().filter(Enrollment::activa).toList();
    }

    @Override
    public int countActiveOf(long courseId) { return activeByCourse(courseId).size(); }

    @Override
    public boolean hasActiveEnrollment(long courseId, long studentPersonId) {
        return activeByCourse(courseId).stream().anyMatch(e -> e.studentPersonId() == studentPersonId);
    }

    @Override
    public int countActiveInPeriod(long periodId, long studentPersonId) {
        return (int) enrollments.values().stream().filter(Enrollment::activa)
                .filter(e -> e.studentPersonId() == studentPersonId)
                .filter(e -> courses.get().findById(e.courseId())
                        .map(course -> course.periodId() == periodId).orElse(false))
                .count();
    }

    @Override
    public long create(long courseId, long studentPersonId) {
        long id = ++sequence;
        enrollments.put(id, new Enrollment(id, courseId, studentPersonId, "ACTIVA",
                OffsetDateTime.now().plusSeconds(id), null, null, null));
        return id;
    }

    @Override
    public void cancel(long enrollmentId) {
        enrollments.computeIfPresent(enrollmentId, (id, e) -> new Enrollment(e.id(), e.courseId(),
                e.studentPersonId(), "CANCELADA", e.enrolledAt(), OffsetDateTime.now(), e.finalGrade(),
                e.approved()));
    }

    @Override
    public void lockStudent(long studentPersonId) { studentLocks.add(studentPersonId); }

    @Override
    public List<StudentEnrollment> byStudent(long studentPersonId) {
        List<StudentEnrollment> result = new ArrayList<>();
        for (Enrollment enrollment : enrollments.values()) {
            if (enrollment.studentPersonId() != studentPersonId) continue;
            Course course = courses.get().findById(enrollment.courseId()).orElseThrow();
            result.add(new StudentEnrollment(enrollment.id(), enrollment.status(), enrollment.finalGrade(),
                    enrollment.approved(), course.id(), course.code(), course.name(), course.credits(),
                    course.periodId(), course.periodCode(), course.periodName(), course.periodStatus()));
        }
        return result;
    }

    @Override
    public int countIncompleteInPeriod(long periodId) {
        return (int) enrollments.values().stream().filter(Enrollment::activa)
                .filter(e -> courses.get().findById(e.courseId())
                        .map(course -> course.periodId() == periodId).orElse(false))
                .filter(e -> {
                    List<GradingCut> cuts = grading.get().cutsOf(
                            courses.get().findById(e.courseId()).orElseThrow().id());
                    if (cuts.isEmpty()) return true;
                    return grading.get().gradesOf(List.of(e.id())).getOrDefault(e.id(), List.of()).stream()
                            .filter(GradeEntry::recorded).count() != cuts.size();
                })
                .count();
    }

    @Override
    public void finalizeGradesOfPeriod(long periodId) {
        finalizations++;
        for (Enrollment enrollment : List.copyOf(enrollments.values())) {
            if (!enrollment.activa()) continue;
            Course course = courses.get().findById(enrollment.courseId()).orElseThrow();
            if (course.periodId() != periodId) continue;
            BigDecimal grade = GradingService.weightedAverage(
                    grading.get().gradesOf(List.of(enrollment.id())).getOrDefault(enrollment.id(), List.of()));
            enrollments.put(enrollment.id(), new Enrollment(enrollment.id(), enrollment.courseId(),
                    enrollment.studentPersonId(), "FINALIZADA", enrollment.enrolledAt(), null, grade,
                    grade.compareTo(new BigDecimal("3.0")) >= 0));
        }
    }

    @Override
    public int countHistoryOf(long courseId) { return byCourse(courseId).size(); }
}
