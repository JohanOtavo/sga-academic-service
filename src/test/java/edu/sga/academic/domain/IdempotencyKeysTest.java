package edu.sga.academic.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class IdempotencyKeysTest {
    @Test
    void acceptsOnlyBoundedSafeKeys() {
        assertTrue(IdempotencyKeys.isValidKey("sga-acceptance:request_123"));
        assertTrue(IdempotencyKeys.isValidKey("a".repeat(128)));
        assertFalse(IdempotencyKeys.isValidKey(null));
        assertFalse(IdempotencyKeys.isValidKey("short"));
        assertFalse(IdempotencyKeys.isValidKey("bad key value"));
        assertFalse(IdempotencyKeys.isValidKey("a".repeat(129)));
    }

    @Test
    void requestHashIsStableAndBoundToOperationAndArguments() {
        String first = IdempotencyKeys.requestHash("enrollment:create", "14", "29");
        assertEquals(first, IdempotencyKeys.requestHash("enrollment:create", "14", "29"));
        assertNotEquals(first, IdempotencyKeys.requestHash("enrollment:create", "14", "30"));
        assertNotEquals(first, IdempotencyKeys.requestHash("enrollment:cancel", "14", "29"));
    }
}
