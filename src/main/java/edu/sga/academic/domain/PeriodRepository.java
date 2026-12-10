package edu.sga.academic.domain;

import java.util.List;
import java.util.Optional;

/** Puerto de acceso a períodos académicos. El dominio no conoce la tabla ni el SQL. */
public interface PeriodRepository {
    Optional<Period> findById(long periodId);

    /** @param status filtro exacto; nulo devuelve todos. */
    List<Period> listing(String status, int limit);

    long create(PeriodDraft draft);

    boolean update(long periodId, PeriodDraft draft);

    void updateStatus(long periodId, String status);

    int countOtherActive(long periodId);

    /**
     * Serializa los cambios de estado de período. Sin este cerrojo dos activaciones simultáneas
     * podrían dejar dos períodos activos, que el sistema no admite (RN-04).
     */
    void lockPeriodInvariant();
}
