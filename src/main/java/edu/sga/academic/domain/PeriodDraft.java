package edu.sga.academic.domain;

import java.time.LocalDate;

public record PeriodDraft(String code, String name, LocalDate startDate, LocalDate endDate) {}
