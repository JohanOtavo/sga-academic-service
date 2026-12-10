package edu.sga.academic.domain;

public record CourseDraft(long periodId, Long teacherPersonId, String code, String name, int credits, int capacity) {}
