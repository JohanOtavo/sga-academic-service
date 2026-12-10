package edu.sga.academic;

import edu.sga.academic.domain.Course;
import edu.sga.academic.domain.Enrollment;
import edu.sga.academic.domain.GradeEntry;
import edu.sga.academic.domain.GradingCut;
import edu.sga.academic.domain.GradingService;
import edu.sga.academic.domain.Period;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Forma de los objetos JSON que devuelve la API. Solo presentación: ninguna regla vive aquí. */
final class AcademicViews {
    private AcademicViews() {}

    static Map<String, Object> period(Period period) {
        return Map.of("periodId", Long.toString(period.id()), "code", period.code(), "name", period.name(),
                "startDate", period.startDate().toString(), "endDate", period.endDate().toString(),
                "status", period.status());
    }

    static Map<String, Object> course(Course course) {
        Map<String, Object> result = new HashMap<>();
        result.put("courseId", Long.toString(course.id()));
        result.put("periodId", Long.toString(course.periodId()));
        result.put("periodCode", course.periodCode());
        result.put("periodName", course.periodName());
        result.put("periodStatus", course.periodStatus());
        result.put("teacherPersonId",
                course.teacherPersonId() == null ? null : Long.toString(course.teacherPersonId()));
        result.put("code", course.code());
        result.put("name", course.name());
        result.put("credits", course.credits());
        result.put("capacity", course.capacity());
        result.put("enrolled", course.enrolled());
        result.put("status", course.status());
        result.put("createdAt", course.createdAt() == null ? null : course.createdAt().toString());
        return result;
    }

    static Map<String, Object> enrollment(Enrollment enrollment) {
        Map<String, Object> result = new HashMap<>();
        result.put("enrollmentId", Long.toString(enrollment.id()));
        result.put("courseId", Long.toString(enrollment.courseId()));
        result.put("studentPersonId", Long.toString(enrollment.studentPersonId()));
        result.put("status", enrollment.status());
        result.put("enrolledAt", enrollment.enrolledAt() == null ? null : enrollment.enrolledAt().toString());
        result.put("cancelledAt", enrollment.cancelledAt() == null ? null : enrollment.cancelledAt().toString());
        return result;
    }

    static Map<String, Object> cut(GradingCut cut) {
        Map<String, Object> result = new HashMap<>();
        result.put("cutId", Long.toString(cut.id()));
        result.put("number", cut.number());
        result.put("weight", cut.weight());
        result.put("description", cut.description());
        return result;
    }

    static Map<String, Object> grade(GradeEntry entry) {
        Map<String, Object> result = new HashMap<>();
        result.put("cutId", Long.toString(entry.cutId()));
        result.put("number", entry.number());
        result.put("weight", entry.weight());
        result.put("description", entry.description());
        result.put("value", entry.value() == null ? null : entry.value().toPlainString());
        result.put("status", entry.status());
        return result;
    }

    static Map<String, Object> gradebook(GradingService.Gradebook gradebook) {
        return Map.of("course", course(gradebook.course()),
                "cuts", gradebook.cuts().stream().map(AcademicViews::cut).toList(),
                "students", gradebook.students().stream().map(AcademicViews::student).toList());
    }

    static Map<String, Object> studentReport(GradingService.StudentReport report) {
        Map<String, Object> result = new HashMap<>();
        result.put("items", report.items().stream().map(AcademicViews::studentCourse).toList());
        result.put("periodAverages", report.periodAverages().stream().map(AcademicViews::periodAverage).toList());
        result.put("periodAverage", plain(report.currentAverage()));
        return result;
    }

    private static Map<String, Object> student(GradingService.StudentRow row) {
        Map<String, Object> result = new HashMap<>();
        result.put("enrollmentId", Long.toString(row.enrollmentId()));
        result.put("studentPersonId", Long.toString(row.studentPersonId()));
        result.put("studentName", row.studentName());
        result.put("grades", row.grades().stream().map(AcademicViews::grade).toList());
        return result;
    }

    private static Map<String, Object> studentCourse(GradingService.StudentCourse item) {
        Map<String, Object> result = new HashMap<>();
        result.put("enrollmentId", Long.toString(item.enrollment().enrollmentId()));
        result.put("courseId", Long.toString(item.enrollment().courseId()));
        result.put("courseCode", item.enrollment().courseCode());
        result.put("courseName", item.enrollment().courseName());
        result.put("credits", item.enrollment().credits());
        result.put("periodCode", item.enrollment().periodCode());
        result.put("periodName", item.enrollment().periodName());
        result.put("periodStatus", item.enrollment().periodStatus());
        result.put("status", item.enrollment().enrollmentStatus());
        result.put("grades", item.grades().stream().map(AcademicViews::grade).toList());
        result.put("weightedContribution", plain(item.contribution()));
        result.put("finalGrade", plain(item.enrollment().finalGrade()));
        result.put("approved", item.enrollment().approved());
        result.put("complete", item.complete());
        return result;
    }

    private static Map<String, Object> periodAverage(GradingService.PeriodAverage average) {
        Map<String, Object> result = new HashMap<>();
        result.put("periodId", Long.toString(average.period().periodId()));
        result.put("periodCode", average.period().periodCode());
        result.put("periodName", average.period().periodName());
        result.put("status", average.period().periodStatus());
        result.put("average", plain(average.average()));
        return result;
    }

    static List<Map<String, Object>> cuts(List<GradingCut> cuts) {
        return cuts.stream().map(AcademicViews::cut).toList();
    }

    private static String plain(BigDecimal value) { return value == null ? null : value.toPlainString(); }
}
