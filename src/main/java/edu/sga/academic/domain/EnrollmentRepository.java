package edu.sga.academic.domain;

import java.util.List;
import java.util.Optional;

public interface EnrollmentRepository {
    Optional<Enrollment> findById(long enrollmentId);

    Optional<Enrollment> findByIdForUpdate(long enrollmentId);

    List<Enrollment> byCourse(long courseId);

    List<Enrollment> activeByCourse(long courseId);

    int countActiveOf(long courseId);

    boolean hasActiveEnrollment(long courseId, long studentPersonId);

    int countActiveInPeriod(long periodId, long studentPersonId);

    long create(long courseId, long studentPersonId);

    void cancel(long enrollmentId);

    /** Serializa las matrículas de un mismo estudiante para que el límite por período se cumpla. */
    void lockStudent(long studentPersonId);

    List<StudentEnrollment> byStudent(long studentPersonId);

    /** Matrículas activas del período a las que les falta algún corte o alguna nota. */
    int countIncompleteInPeriod(long periodId);

    /** Calcula y guarda la nota definitiva de las matrículas activas del período. */
    void finalizeGradesOfPeriod(long periodId);

    /** Cursos en los que el estudiante tiene historial, activo o no. */
    int countHistoryOf(long courseId);
}
