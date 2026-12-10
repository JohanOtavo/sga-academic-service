package edu.sga.academic.domain;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

public record Enrollment(long id, long courseId, long studentPersonId, String status, OffsetDateTime enrolledAt,
        OffsetDateTime cancelledAt, BigDecimal finalGrade, Boolean approved) {

    public boolean activa() { return "ACTIVA".equals(status); }
}
