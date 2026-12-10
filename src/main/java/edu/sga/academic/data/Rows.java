package edu.sga.academic.data;

import edu.sga.academic.domain.Course;
import edu.sga.academic.domain.Enrollment;
import edu.sga.academic.domain.Period;
import edu.sga.academic.domain.StudentEnrollment;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;

/** Traducción de filas de la base a los tipos del dominio. Un solo lugar por tipo. */
final class Rows {
    private Rows() {}

    static Period period(Map<String, Object> row) {
        return new Period(number(row.get("id")), (String) row.get("code"), (String) row.get("name"),
                date(row.get("start_date")), date(row.get("end_date")), (String) row.get("status"));
    }

    static Course course(Map<String, Object> row) {
        return new Course(number(row.get("id")), number(row.get("period_id")), (String) row.get("period_code"),
                (String) row.get("period_name"), (String) row.get("period_status"),
                row.get("teacher_person_id") == null ? null : number(row.get("teacher_person_id")),
                (String) row.get("code"), (String) row.get("name"),
                (int) number(row.get("credits")), (int) number(row.get("capacity")),
                (int) number(row.get("enrolled")), (String) row.get("status"), instant(row.get("created_at")));
    }

    static Enrollment enrollment(Map<String, Object> row) {
        return new Enrollment(number(row.get("id")), number(row.get("course_id")),
                number(row.get("student_person_id")), (String) row.get("status"), instant(row.get("enrolled_at")),
                instant(row.get("cancelled_at")), (BigDecimal) row.get("final_grade"),
                (Boolean) row.get("approved"));
    }

    static StudentEnrollment studentEnrollment(Map<String, Object> row) {
        return new StudentEnrollment(number(row.get("enrollment_id")), (String) row.get("enrollment_status"),
                (BigDecimal) row.get("final_grade"), (Boolean) row.get("approved"), number(row.get("course_id")),
                (String) row.get("code"), (String) row.get("name"), (int) number(row.get("credits")),
                number(row.get("period_id")), (String) row.get("period_code"), (String) row.get("period_name"),
                (String) row.get("period_status"));
    }

    static long number(Object value) {
        if (value instanceof Number count) return count.longValue();
        throw new IllegalStateException("Se esperaba un número y llegó: " + value);
    }

    static LocalDate date(Object value) {
        if (value instanceof LocalDate day) return day;
        if (value instanceof java.sql.Date day) return day.toLocalDate();
        throw new IllegalStateException("Tipo de fecha inesperado: " + value);
    }

    /** El driver entrega timestamptz como java.sql.Timestamp; se normaliza a UTC en ISO-8601. */
    static OffsetDateTime instant(Object value) {
        if (value == null) return null;
        if (value instanceof OffsetDateTime moment) return moment;
        if (value instanceof java.sql.Timestamp stamp) return stamp.toInstant().atOffset(ZoneOffset.UTC);
        throw new IllegalStateException("Tipo de marca de tiempo inesperado: " + value.getClass());
    }
}
