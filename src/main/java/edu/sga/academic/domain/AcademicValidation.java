package edu.sga.academic.domain;

import edu.sga.academic.domain.AcademicException.Kind;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/** Lectura y comprobación de los datos que llegan del cliente. Sin HTTP: devuelve o lanza. */
public final class AcademicValidation {
    public static final List<String> PERIOD_STATUSES = List.of("PLANEADO", "ACTIVO", "CERRADO");
    public static final List<String> COURSE_STATUSES = List.of("CREADO", "DISPONIBLE", "INACTIVO");
    public static final int MAX_CUTS = 10;
    public static final int MAX_GRADES_PER_REQUEST = 500;
    public static final BigDecimal MAX_GRADE = new BigDecimal("5.0");
    public static final BigDecimal FULL_WEIGHT = new BigDecimal("100");

    private AcademicValidation() {}

    public static PeriodDraft periodDraft(Map<String, Object> body) {
        String code = text(body.get("code")).trim().toUpperCase();
        String name = text(body.get("name")).trim();
        LocalDate start = date(body.get("startDate"));
        LocalDate end = date(body.get("endDate"));
        if (code.isBlank() || code.length() > 10 || name.isBlank() || name.length() > 60
                || start == null || end == null || start.isAfter(end)) {
            throw invalid("Revisa el código, nombre y rango de fechas del período.");
        }
        return new PeriodDraft(code, name, start, end);
    }

    public static CourseDraft courseDraft(Map<String, Object> body) {
        long periodId = positive(body.get("periodId"), "periodId");
        Object rawTeacher = body.get("teacherPersonId");
        Long teacherId = rawTeacher == null || text(rawTeacher).isBlank()
                ? null : positive(rawTeacher, "teacherPersonId");
        String code = text(body.get("code")).trim().toUpperCase();
        String name = text(body.get("name")).trim();
        long credits = positive(body.get("credits"), "credits");
        long capacity = positive(body.get("capacity"), "capacity");
        if (code.isBlank() || code.length() > 15 || name.isBlank() || name.length() > 80
                || credits > 10 || capacity > 10_000) {
            throw invalid("Revisa período, código, nombre, créditos y cupo.");
        }
        return new CourseDraft(periodId, teacherId, code, name, (int) credits, (int) capacity);
    }

    /** Los cortes se renumeran de 1 a n y sus porcentajes deben sumar exactamente 100. */
    public static List<CutDraft> cutDrafts(Object raw) {
        if (!(raw instanceof List<?> items) || items.isEmpty() || items.size() > MAX_CUTS) {
            throw invalid("Define entre uno y diez cortes.");
        }
        List<CutDraft> result = new java.util.ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        int number = 0;
        for (Object item : items) {
            if (!(item instanceof Map<?, ?> cut)) throw invalid("La definición de cortes no es válida.");
            BigDecimal weight = decimal(cut.get("weight"));
            String description = text(cut.get("description")).trim();
            if (weight == null || weight.signum() <= 0 || weight.compareTo(FULL_WEIGHT) > 0 || weight.scale() > 2
                    || description.isBlank() || description.length() > 60) {
                throw invalid("Cada corte requiere descripción y porcentaje válido.");
            }
            total = total.add(weight);
            result.add(new CutDraft(++number, weight, description));
        }
        if (total.compareTo(FULL_WEIGHT) != 0) {
            throw new AcademicException(Kind.VALIDATION, "CUT_WEIGHTS_INVALID",
                    "Los porcentajes de los cortes deben sumar exactamente 100%.");
        }
        return List.copyOf(result);
    }

    /** Notas del envío: rango 0.0–5.0 con un decimal y sin pares (matrícula, corte) repetidos. */
    public static List<GradeTarget> gradeTargets(Object raw) {
        if (!(raw instanceof List<?> items) || items.isEmpty() || items.size() > MAX_GRADES_PER_REQUEST) {
            throw invalid("Incluye notas válidas para guardar.");
        }
        java.util.Set<String> seen = new java.util.HashSet<>();
        List<GradeTarget> result = new java.util.ArrayList<>();
        for (Object value : items) {
            if (!(value instanceof Map<?, ?> item)) throw invalid("La lista de notas no es válida.");
            long enrollmentId = positive(item.get("enrollmentId"), "enrollmentId");
            long cutId = positive(item.get("cutId"), "cutId");
            BigDecimal score = decimal(item.get("value"));
            if (score == null || score.scale() > 1 || score.signum() < 0 || score.compareTo(MAX_GRADE) > 0) {
                throw new AcademicException(Kind.VALIDATION, "GRADE_OUT_OF_RANGE",
                        "La nota debe estar entre 0.0 y 5.0 con un decimal.");
            }
            if (!seen.add(enrollmentId + ":" + cutId)) {
                throw new AcademicException(Kind.VALIDATION, "DUPLICATE_GRADE", "Hay notas duplicadas en el envío.");
            }
            result.add(new GradeTarget(enrollmentId, cutId,
                    score.setScale(1, java.math.RoundingMode.UNNECESSARY)));
        }
        return List.copyOf(result);
    }

    public static String periodStatus(Object value) {
        String status = text(value);
        if (!PERIOD_STATUSES.contains(status)) throw invalid("Selecciona un estado válido.");
        return status;
    }

    public static String courseStatus(Object value) {
        String status = text(value);
        if (!COURSE_STATUSES.contains(status)) throw invalid("Selecciona un estado válido.");
        return status;
    }

    public static AcademicException invalid(String message) {
        return new AcademicException(Kind.VALIDATION, "VALIDATION_ERROR", message);
    }

    public static long positive(Object value, String field) {
        try {
            long number = Long.parseLong(String.valueOf(value).trim());
            if (number < 1) throw new NumberFormatException(field);
            return number;
        } catch (RuntimeException notANumber) {
            throw invalid("El campo " + field + " debe ser un número positivo.");
        }
    }

    public static BigDecimal decimal(Object value) {
        try {
            return value == null ? null : new BigDecimal(value.toString());
        } catch (NumberFormatException notANumber) {
            return null;
        }
    }

    public static LocalDate date(Object value) {
        try {
            return LocalDate.parse(text(value));
        } catch (RuntimeException notADate) {
            return null;
        }
    }

    public static String text(Object value) { return value instanceof String text ? text : ""; }
}
