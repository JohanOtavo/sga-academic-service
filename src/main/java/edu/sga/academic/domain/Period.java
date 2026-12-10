package edu.sga.academic.domain;

import java.time.LocalDate;

public record Period(long id, String code, String name, LocalDate startDate, LocalDate endDate, String status) {
    public boolean active() { return "ACTIVO".equals(status); }

    public boolean closed() { return "CERRADO".equals(status); }
}
