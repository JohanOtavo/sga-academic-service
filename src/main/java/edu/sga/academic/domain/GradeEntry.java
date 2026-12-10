package edu.sga.academic.domain;

import java.math.BigDecimal;

/** Nota de un corte para una matrícula. {@code value} nulo significa que aún no se registró. */
public record GradeEntry(long cutId, int number, BigDecimal weight, String description, BigDecimal value,
        String status) {

    public boolean recorded() { return value != null; }
}
