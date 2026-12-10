package edu.sga.academic.domain;

import java.math.BigDecimal;

/** Matrícula de un estudiante junto al curso y período a los que pertenece. */
public record StudentEnrollment(long enrollmentId, String enrollmentStatus, BigDecimal finalGrade, Boolean approved,
        long courseId, String courseCode, String courseName, int credits, long periodId, String periodCode,
        String periodName, String periodStatus) {}
