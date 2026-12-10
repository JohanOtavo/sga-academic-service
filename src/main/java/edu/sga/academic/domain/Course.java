package edu.sga.academic.domain;

import java.time.OffsetDateTime;

public record Course(long id, long periodId, String periodCode, String periodName, String periodStatus,
        Long teacherPersonId, String code, String name, int credits, int capacity, int enrolled, String status,
        OffsetDateTime createdAt) {

    public boolean inActivePeriod() { return "ACTIVO".equals(periodStatus); }

    public boolean available() { return "DISPONIBLE".equals(status); }

    public boolean taughtBy(long teacherId) { return teacherPersonId != null && teacherPersonId == teacherId; }
}
