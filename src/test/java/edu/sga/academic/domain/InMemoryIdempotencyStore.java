package edu.sga.academic.domain;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/** Registro de respuestas en memoria, con el mismo cerrojo por clave que la versión real. */
public class InMemoryIdempotencyStore implements IdempotencyStore {
    private final Map<String, StoredResponse> stored = new LinkedHashMap<>();
    public int locks;

    @Override
    public void lock(String operation, String key) { locks++; }

    @Override
    public Optional<StoredResponse> find(String operation, String key) {
        return Optional.ofNullable(stored.get(operation + ":" + key));
    }

    @Override
    public void store(String operation, String key, String requestHash, int status, Map<String, Object> body) {
        stored.put(operation + ":" + key, new StoredResponse(requestHash, status, Map.copyOf(body)));
    }
}
