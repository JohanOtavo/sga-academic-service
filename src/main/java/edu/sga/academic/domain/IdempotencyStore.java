package edu.sga.academic.domain;

import java.util.Map;
import java.util.Optional;

/**
 * Registro de respuestas ya emitidas para una clave de idempotencia. Permite que un reintento
 * de la app móvil, tras una pérdida de red, devuelva la misma matrícula en vez de crear otra.
 */
public interface IdempotencyStore {
    /** Serializa los reintentos de la misma clave antes de consultarla. */
    void lock(String operation, String key);

    Optional<StoredResponse> find(String operation, String key);

    void store(String operation, String key, String requestHash, int status, Map<String, Object> body);

    record StoredResponse(String requestHash, int status, Map<String, Object> body) {}
}
