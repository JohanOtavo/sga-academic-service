package edu.sga.academic.domain;

import java.util.List;
import java.util.Optional;

public interface CourseRepository {
    Optional<Course> findById(long courseId);

    List<Course> listing(Long periodId, String status, String search);

    List<Course> taughtBy(long teacherPersonId);

    long create(CourseDraft draft);

    boolean update(long courseId, CourseDraft draft);

    void updateStatus(long courseId, String status);

    /** Bloquea la fila del curso para que dos matrículas no consuman el mismo cupo. */
    void lockForEnrollment(long courseId);
}
