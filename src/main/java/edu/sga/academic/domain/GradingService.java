package edu.sga.academic.domain;

import edu.sga.academic.domain.AcademicException.Kind;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Reglas de cortes, planilla de notas y promedios ponderados. */
@Service
public class GradingService {
    private static final BigDecimal PERCENT = new BigDecimal("100");
    private static final int WEIGHTED_SCALE = 4;

    private final GradingRepository grading;
    private final EnrollmentRepository enrollments;
    private final CourseService courses;
    private final PersonDirectory people;

    public GradingService(GradingRepository grading, EnrollmentRepository enrollments, CourseService courses,
            PersonDirectory people) {
        this.grading = grading;
        this.enrollments = enrollments;
        this.courses = courses;
        this.people = people;
    }

    public CutSheet cutsOf(long courseId) {
        courses.get(courseId);
        int recorded = grading.gradeCountOf(courseId);
        return new CutSheet(grading.cutsOf(courseId), recorded, recorded == 0);
    }

    /** Los cortes solo se pueden redefinir mientras no haya ninguna nota registrada (RN-11). */
    public CutSheet replaceCuts(long courseId, Object rawItems) {
        courses.get(courseId);
        if (grading.gradeCountOf(courseId) > 0) {
            throw new AcademicException(Kind.CONFLICT, "GRADES_ALREADY_RECORDED",
                    "No se pueden cambiar los cortes cuando ya hay notas registradas.");
        }
        grading.replaceCuts(courseId, AcademicValidation.cutDrafts(rawItems));
        return new CutSheet(grading.cutsOf(courseId), 0, true);
    }

    public Gradebook gradebook(long courseId, long teacherPersonId) {
        Course course = courses.ownedBy(courseId, teacherPersonId);
        List<Enrollment> active = enrollments.activeByCourse(courseId);
        Map<String, String> names = people.namesOf(
                active.stream().map(enrollment -> Long.toString(enrollment.studentPersonId())).toList());
        Map<Long, List<GradeEntry>> grades = grading.gradesOf(active.stream().map(Enrollment::id).toList());
        List<StudentRow> students = active.stream()
                .map(enrollment -> new StudentRow(enrollment.id(), enrollment.studentPersonId(),
                        names.getOrDefault(Long.toString(enrollment.studentPersonId()), "Estudiante"),
                        grades.getOrDefault(enrollment.id(), List.of())))
                .toList();
        return new Gradebook(course, grading.cutsOf(courseId), students);
    }

    /**
     * Registra o corrige notas. El período debe estar activo (RN-13); una nota que no cambia de
     * valor no se reescribe, para no dejar una corrección falsa en la auditoría.
     */
    public Gradebook saveGrades(long courseId, long teacherPersonId, Object rawItems) {
        Course course = courses.ownedBy(courseId, teacherPersonId);
        if (!course.inActivePeriod()) {
            throw new AcademicException(Kind.CONFLICT, "PERIOD_NOT_ACTIVE",
                    "El período no está activo; las notas son de solo lectura.");
        }
        List<GradeTarget> targets = AcademicValidation.gradeTargets(rawItems);
        for (GradeTarget target : targets) {
            if (!grading.targetBelongsToCourse(target.enrollmentId(), courseId, target.cutId())) {
                throw new AcademicException(Kind.UNPROCESSABLE, "GRADE_TARGET_INVALID",
                        "La matrícula o corte no corresponde a este curso activo.");
            }
        }
        for (GradeTarget target : targets) {
            grading.findForUpdate(target.enrollmentId(), target.cutId()).ifPresentOrElse(stored -> {
                if (stored.value().compareTo(target.value()) != 0) {
                    grading.correctGrade(stored.id(), stored.value(), target.value(), teacherPersonId);
                }
            }, () -> grading.insertGrade(target.enrollmentId(), target.cutId(), target.value(), teacherPersonId));
        }
        return gradebook(courseId, teacherPersonId);
    }

    /** Cursos del estudiante con su nota ponderada y el promedio de cada período. */
    public StudentReport studentReport(long studentPersonId) {
        List<StudentEnrollment> rows = enrollments.byStudent(studentPersonId);
        Map<Long, List<GradeEntry>> grades = grading.gradesOf(
                rows.stream().map(StudentEnrollment::enrollmentId).toList());
        List<StudentCourse> items = new ArrayList<>();
        Map<Long, BigDecimal> weighted = new LinkedHashMap<>();
        Map<Long, Integer> credits = new LinkedHashMap<>();
        Map<Long, StudentEnrollment> periodOf = new LinkedHashMap<>();
        for (StudentEnrollment row : rows) {
            List<GradeEntry> entries = grades.getOrDefault(row.enrollmentId(), List.of());
            BigDecimal contribution = weightedAverage(entries);
            boolean complete = !entries.isEmpty() && entries.stream().allMatch(GradeEntry::recorded);
            items.add(new StudentCourse(row, entries, contribution, complete));
            if (complete) {
                weighted.merge(row.periodId(), contribution.multiply(BigDecimal.valueOf(row.credits())),
                        BigDecimal::add);
                credits.merge(row.periodId(), row.credits(), Integer::sum);
                periodOf.putIfAbsent(row.periodId(), row);
            }
        }
        List<PeriodAverage> averages = weighted.keySet().stream()
                .map(periodId -> new PeriodAverage(periodOf.get(periodId),
                        weighted.get(periodId).divide(BigDecimal.valueOf(credits.get(periodId)), 1,
                                RoundingMode.HALF_UP)))
                .toList();
        BigDecimal current = averages.stream()
                .filter(average -> "ACTIVO".equals(average.period().periodStatus()))
                .map(PeriodAverage::average).findFirst()
                .orElse(averages.isEmpty() ? null : averages.getFirst().average());
        return new StudentReport(items, averages, current);
    }

    /** Suma de nota por peso, con un decimal. Los cortes sin nota aportan cero. */
    static BigDecimal weightedAverage(List<GradeEntry> entries) {
        BigDecimal total = BigDecimal.ZERO;
        for (GradeEntry entry : entries) {
            if (!entry.recorded()) continue;
            total = total.add(entry.value().multiply(entry.weight())
                    .divide(PERCENT, WEIGHTED_SCALE, RoundingMode.HALF_UP));
        }
        return total.setScale(1, RoundingMode.HALF_UP);
    }

    public record CutSheet(List<GradingCut> cuts, int gradeCount, boolean editable) {}

    public record StudentRow(long enrollmentId, long studentPersonId, String studentName, List<GradeEntry> grades) {}

    public record Gradebook(Course course, List<GradingCut> cuts, List<StudentRow> students) {}

    public record StudentCourse(StudentEnrollment enrollment, List<GradeEntry> grades, BigDecimal contribution,
            boolean complete) {}

    public record PeriodAverage(StudentEnrollment period, BigDecimal average) {}

    public record StudentReport(List<StudentCourse> items, List<PeriodAverage> periodAverages,
            BigDecimal currentAverage) {}
}
