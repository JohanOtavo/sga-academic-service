package edu.sga.academic.domain;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Supplier;

/** Cortes y notas en memoria, con la misma auditoría de registro y corrección. */
public class InMemoryGradingRepository implements GradingRepository {
    private final Map<Long, List<CutDraft>> cutsByCourse = new LinkedHashMap<>();
    private final Map<Long, Long> courseOfCut = new LinkedHashMap<>();
    private final Map<String, Long> cutIds = new LinkedHashMap<>();
    private final Map<String, Stored> grades = new LinkedHashMap<>();
    private final Supplier<InMemoryEnrollmentRepository> enrollments;
    public final List<String> audit = new ArrayList<>();
    private long cutSequence;
    private long gradeSequence;

    public InMemoryGradingRepository(Supplier<InMemoryEnrollmentRepository> enrollments) {
        this.enrollments = enrollments;
    }

    @Override
    public List<GradingCut> cutsOf(long courseId) {
        List<GradingCut> result = new ArrayList<>();
        for (CutDraft cut : cutsByCourse.getOrDefault(courseId, List.of())) {
            result.add(new GradingCut(cutIds.get(key(courseId, cut.number())), cut.number(), cut.weight(),
                    cut.description()));
        }
        return result;
    }

    @Override
    public int gradeCountOf(long courseId) {
        return (int) grades.values().stream()
                .filter(stored -> courseOfCut.get(stored.cutId()) == courseId).count();
    }

    @Override
    public void replaceCuts(long courseId, List<CutDraft> cuts) {
        cutsByCourse.put(courseId, List.copyOf(cuts));
        for (CutDraft cut : cuts) {
            long id = cutIds.computeIfAbsent(key(courseId, cut.number()), name -> ++cutSequence);
            courseOfCut.put(id, courseId);
        }
    }

    @Override
    public Map<Long, List<GradeEntry>> gradesOf(List<Long> enrollmentIds) {
        Map<Long, List<GradeEntry>> result = new LinkedHashMap<>();
        for (Long enrollmentId : enrollmentIds) {
            List<GradeEntry> entries = new ArrayList<>();
            long courseId = enrollments.get().findById(enrollmentId).map(Enrollment::courseId).orElse(0L);
            for (GradingCut cut : cutsOf(courseId)) {
                Stored stored = grades.get(enrollmentId + ":" + cut.id());
                entries.add(new GradeEntry(cut.id(), cut.number(), cut.weight(), cut.description(),
                        stored == null ? null : stored.value(), stored == null ? "PENDIENTE" : stored.status()));
            }
            result.put(enrollmentId, entries);
        }
        return result;
    }

    @Override
    public boolean targetBelongsToCourse(long enrollmentId, long courseId, long cutId) {
        boolean activeHere = enrollments.get().findById(enrollmentId)
                .map(enrollment -> enrollment.activa() && enrollment.courseId() == courseId).orElse(false);
        return activeHere && courseId == courseOfCut.getOrDefault(cutId, -1L);
    }

    @Override
    public Optional<StoredGrade> findForUpdate(long enrollmentId, long cutId) {
        Stored stored = grades.get(enrollmentId + ":" + cutId);
        return stored == null ? Optional.empty() : Optional.of(new StoredGrade(stored.id(), stored.value()));
    }

    @Override
    public void insertGrade(long enrollmentId, long cutId, BigDecimal value, long actorPersonId) {
        grades.put(enrollmentId + ":" + cutId, new Stored(++gradeSequence, cutId, value, "REGISTRADA"));
        audit.add("REGISTRO:" + enrollmentId + ":" + cutId + ":" + value.toPlainString() + ":" + actorPersonId);
    }

    @Override
    public void correctGrade(long gradeId, BigDecimal previous, BigDecimal value, long actorPersonId) {
        grades.replaceAll((name, stored) -> stored.id() == gradeId
                ? new Stored(stored.id(), stored.cutId(), value, "CORREGIDA") : stored);
        audit.add("CORRECCION:" + gradeId + ":" + previous.toPlainString() + ":" + value.toPlainString()
                + ":" + actorPersonId);
    }

    private static String key(long courseId, int number) { return courseId + "#" + number; }

    private record Stored(long id, long cutId, BigDecimal value, String status) {}
}
