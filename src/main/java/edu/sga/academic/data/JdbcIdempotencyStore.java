package edu.sga.academic.data;

import edu.sga.academic.domain.IdempotencyStore;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Respuestas de matrícula ya emitidas. Solo se guardan los campos que el cliente necesita
 * reproducir, de modo que un reintento reciba exactamente lo que recibió la primera vez.
 */
@Repository
public class JdbcIdempotencyStore implements IdempotencyStore {
    /** Semilla del hash que deriva el identificador del cerrojo por clave. */
    private static final long LOCK_SEED = 981_241L;
    private static final List<String> FIELDS =
            List.of("enrollmentId", "courseId", "studentPersonId", "status", "enrolledAt", "cancelledAt");

    private final JdbcTemplate jdbc;

    public JdbcIdempotencyStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void lock(String operation, String key) {
        jdbc.queryForList("SELECT pg_advisory_xact_lock(hashtextextended(?, ?))", operation + ":" + key, LOCK_SEED);
    }

    @Override
    public Optional<StoredResponse> find(String operation, String key) {
        List<Map<String, Object>> rows = jdbc.queryForList("""
                SELECT request_hash,response_status,
                    response_body->>'enrollmentId' AS "enrollmentId",
                    response_body->>'courseId' AS "courseId",
                    response_body->>'studentPersonId' AS "studentPersonId",
                    response_body->>'status' AS "status",
                    response_body->>'enrolledAt' AS "enrolledAt",
                    response_body->>'cancelledAt' AS "cancelledAt"
                FROM idempotency_request WHERE operation=? AND idempotency_key=?
                """, operation, key);
        if (rows.isEmpty()) return Optional.empty();
        Map<String, Object> row = rows.getFirst();
        Map<String, Object> body = new HashMap<>();
        for (String field : FIELDS) body.put(field, row.get(field));
        return Optional.of(new StoredResponse(String.valueOf(row.get("request_hash")).trim(),
                (int) Rows.number(row.get("response_status")), body));
    }

    @Override
    public void store(String operation, String key, String requestHash, int status, Map<String, Object> body) {
        jdbc.update("""
                INSERT INTO idempotency_request(operation,idempotency_key,request_hash,response_status,response_body)
                VALUES(?,?,?,?,jsonb_build_object('enrollmentId',?::text,'courseId',?::text,
                    'studentPersonId',?::text,'status',?::text,'enrolledAt',?::text,'cancelledAt',?::text))
                """, operation, key, requestHash, status, body.get("enrollmentId"), body.get("courseId"),
                body.get("studentPersonId"), body.get("status"), body.get("enrolledAt"), body.get("cancelledAt"));
    }
}
