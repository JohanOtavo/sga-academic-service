package edu.sga.academic.domain;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public interface GradingRepository {
    List<GradingCut> cutsOf(long courseId);

    int gradeCountOf(long courseId);

    void replaceCuts(long courseId, List<CutDraft> cuts);

    /** Notas por matrícula, con una entrada por corte del curso incluso si aún no tiene nota. */
    Map<Long, List<GradeEntry>> gradesOf(List<Long> enrollmentIds);

    /** Cierto si la matrícula está activa en el curso y el corte pertenece a ese curso. */
    boolean targetBelongsToCourse(long enrollmentId, long courseId, long cutId);

    Optional<StoredGrade> findForUpdate(long enrollmentId, long cutId);

    void insertGrade(long enrollmentId, long cutId, BigDecimal value, long actorPersonId);

    void correctGrade(long gradeId, BigDecimal previous, BigDecimal value, long actorPersonId);

    record StoredGrade(long id, BigDecimal value) {}
}
