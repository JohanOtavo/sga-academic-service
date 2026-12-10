package edu.sga.academic.domain;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Períodos en memoria, con la misma clave única de código que el esquema real. */
public class InMemoryPeriodRepository implements PeriodRepository {
    private final Map<Long, Period> periods = new LinkedHashMap<>();
    public int locks;
    private long sequence;

    @Override
    public Optional<Period> findById(long periodId) {
        return Optional.ofNullable(periods.get(periodId));
    }

    @Override
    public List<Period> listing(String status, int limit) {
        return periods.values().stream()
                .filter(period -> status == null || status.equals(period.status()))
                .sorted(Comparator.comparing(Period::startDate).reversed())
                .limit(limit).toList();
    }

    @Override
    public long create(PeriodDraft draft) {
        requireFreeCode(draft.code(), 0L);
        long id = ++sequence;
        periods.put(id, new Period(id, draft.code(), draft.name(), draft.startDate(), draft.endDate(), "PLANEADO"));
        return id;
    }

    @Override
    public boolean update(long periodId, PeriodDraft draft) {
        if (!periods.containsKey(periodId)) return false;
        requireFreeCode(draft.code(), periodId);
        Period existing = periods.get(periodId);
        periods.put(periodId, new Period(periodId, draft.code(), draft.name(), draft.startDate(), draft.endDate(),
                existing.status()));
        return true;
    }

    @Override
    public void updateStatus(long periodId, String status) {
        periods.computeIfPresent(periodId, (id, period) -> new Period(period.id(), period.code(), period.name(),
                period.startDate(), period.endDate(), status));
    }

    @Override
    public int countOtherActive(long periodId) {
        return (int) periods.values().stream()
                .filter(period -> period.id() != periodId && period.active()).count();
    }

    @Override
    public void lockPeriodInvariant() { locks++; }

    /** Alta directa para preparar escenarios sin pasar por las reglas. */
    public Period given(String code, String status) {
        long id = create(new PeriodDraft(code, "Período " + code,
                java.time.LocalDate.of(2026, 1, 1).plusDays(sequence), java.time.LocalDate.of(2026, 6, 30)));
        updateStatus(id, status);
        return periods.get(id);
    }

    public List<Period> all() { return new ArrayList<>(periods.values()); }

    private void requireFreeCode(String code, long exceptId) {
        boolean taken = periods.values().stream()
                .anyMatch(period -> period.id() != exceptId && period.code().equals(code));
        if (taken) {
            throw new AcademicException(AcademicException.Kind.CONFLICT, "PERIOD_CODE_EXISTS",
                    "Ya existe un período con ese código.");
        }
    }
}
