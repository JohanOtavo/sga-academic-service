package edu.sga.academic.data;

import edu.sga.academic.domain.AcademicException;
import edu.sga.academic.domain.AcademicException.Kind;
import edu.sga.academic.domain.Period;
import edu.sga.academic.domain.PeriodDraft;
import edu.sga.academic.domain.PeriodRepository;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcPeriodRepository implements PeriodRepository {
    /** Identificador del cerrojo que serializa los cambios de estado de período. */
    private static final long PERIOD_LOCK = 761_902L;

    private final JdbcTemplate jdbc;

    public JdbcPeriodRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<Period> findById(long periodId) {
        List<Map<String, Object>> rows = jdbc.queryForList("SELECT * FROM academic_period WHERE id=?", periodId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(Rows.period(rows.getFirst()));
    }

    @Override
    public List<Period> listing(String status, int limit) {
        String order = " ORDER BY start_date DESC, id DESC LIMIT ?";
        List<Map<String, Object>> rows = status == null
                ? jdbc.queryForList("SELECT * FROM academic_period" + order, limit)
                : jdbc.queryForList("SELECT * FROM academic_period WHERE status=?" + order, status, limit);
        return rows.stream().map(Rows::period).toList();
    }

    @Override
    public long create(PeriodDraft draft) {
        try {
            Long id = jdbc.queryForObject(
                    "INSERT INTO academic_period(code,name,start_date,end_date) VALUES(?,?,?,?) RETURNING id",
                    Long.class, draft.code(), draft.name(), draft.startDate(), draft.endDate());
            if (id == null) throw new IllegalStateException("La inserción del período no devolvió identificador.");
            return id;
        } catch (DuplicateKeyException duplicate) {
            throw codeTaken();
        }
    }

    @Override
    public boolean update(long periodId, PeriodDraft draft) {
        try {
            return jdbc.update("""
                    UPDATE academic_period SET code=?,name=?,start_date=?,end_date=?,updated_at=now() WHERE id=?
                    """, draft.code(), draft.name(), draft.startDate(), draft.endDate(), periodId) > 0;
        } catch (DuplicateKeyException duplicate) {
            throw codeTaken();
        }
    }

    @Override
    public void updateStatus(long periodId, String status) {
        jdbc.update("UPDATE academic_period SET status=?,updated_at=now() WHERE id=?", status, periodId);
    }

    @Override
    public int countOtherActive(long periodId) {
        Integer count = jdbc.queryForObject(
                "SELECT count(*) FROM academic_period WHERE status='ACTIVO' AND id<>?", Integer.class, periodId);
        return count == null ? 0 : count;
    }

    @Override
    public void lockPeriodInvariant() {
        jdbc.queryForList("SELECT pg_advisory_xact_lock(?)", PERIOD_LOCK);
    }

    private static AcademicException codeTaken() {
        return new AcademicException(Kind.CONFLICT, "PERIOD_CODE_EXISTS", "Ya existe un período con ese código.");
    }
}
