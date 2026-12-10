package edu.sga.academic.domain;

import java.time.OffsetDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/** Cursos en memoria. El estado del período se resuelve en cada lectura, como hace el JOIN real. */
public class InMemoryCourseRepository implements CourseRepository {
    private final Map<Long, Stored> courses = new LinkedHashMap<>();
    private final Supplier<InMemoryPeriodRepository> periods;
    public int enrollmentLocks;
    private long sequence;

    public InMemoryCourseRepository(Supplier<InMemoryPeriodRepository> periods) {
        this.periods = periods;
    }

    @Override
    public Optional<Course> findById(long courseId) {
        return Optional.ofNullable(courses.get(courseId)).map(this::toCourse);
    }

    @Override
    public List<Course> listing(Long periodId, String status, String search) {
        return courses.values().stream().map(this::toCourse)
                .filter(course -> periodId == null || course.periodId() == periodId)
                .filter(course -> status == null || status.equals(course.status()))
                .filter(course -> search == null || search.isBlank()
                        || (course.code() + course.name()).toLowerCase().contains(search.trim().toLowerCase()))
                .toList();
    }

    @Override
    public List<Course> taughtBy(long teacherPersonId) {
        return courses.values().stream().map(this::toCourse)
                .filter(course -> course.taughtBy(teacherPersonId)).toList();
    }

    @Override
    public long create(CourseDraft draft) {
        requireFreeCode(draft, 0L);
        long id = ++sequence;
        courses.put(id, new Stored(id, draft, "CREADO", OffsetDateTime.now().plusSeconds(id)));
        return id;
    }

    @Override
    public boolean update(long courseId, CourseDraft draft) {
        Stored existing = courses.get(courseId);
        if (existing == null) return false;
        requireFreeCode(draft, courseId);
        courses.put(courseId, new Stored(courseId, draft, existing.status(), existing.createdAt()));
        return true;
    }

    @Override
    public void updateStatus(long courseId, String status) {
        courses.computeIfPresent(courseId,
                (id, stored) -> new Stored(id, stored.draft(), status, stored.createdAt()));
    }

    @Override
    public void lockForEnrollment(long courseId) { enrollmentLocks++; }

    /** Alta directa de un curso ya publicado, para preparar escenarios de matrícula. */
    public Course given(long periodId, Long teacherId, String code, int credits, int capacity, String status) {
        long id = create(new CourseDraft(periodId, teacherId, code, "Curso " + code, credits, capacity));
        updateStatus(id, status);
        return toCourse(courses.get(id));
    }

    private Course toCourse(Stored stored) {
        Period period = periods.get().findById(stored.draft().periodId()).orElse(null);
        int enrolled = enrolledOf == null ? 0 : enrolledOf.applyAsInt(stored.id());
        return new Course(stored.id(), stored.draft().periodId(),
                period == null ? null : period.code(), period == null ? null : period.name(),
                period == null ? null : period.status(), stored.draft().teacherPersonId(), stored.draft().code(),
                stored.draft().name(), stored.draft().credits(), stored.draft().capacity(), enrolled,
                stored.status(), stored.createdAt());
    }

    /** Fuente del contador de matriculados, que en la base es una subconsulta. */
    public java.util.function.LongToIntFunction enrolledOf;

    private void requireFreeCode(CourseDraft draft, long exceptId) {
        boolean taken = courses.values().stream().anyMatch(stored -> stored.id() != exceptId
                && stored.draft().periodId() == draft.periodId() && stored.draft().code().equals(draft.code()));
        if (taken) {
            throw new AcademicException(AcademicException.Kind.CONFLICT, "COURSE_CODE_EXISTS",
                    "Ya existe un curso con ese código en el período.");
        }
    }

    private record Stored(long id, CourseDraft draft, String status, OffsetDateTime createdAt) {}
}
