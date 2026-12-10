package edu.sga.academic.domain;

import java.math.BigDecimal;

public record GradeTarget(long enrollmentId, long cutId, BigDecimal value) {}
