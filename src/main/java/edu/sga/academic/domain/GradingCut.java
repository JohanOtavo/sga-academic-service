package edu.sga.academic.domain;

import java.math.BigDecimal;

public record GradingCut(long id, int number, BigDecimal weight, String description) {}
