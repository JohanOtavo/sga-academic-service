package edu.sga.academic.domain;

/**
 * Fallo de una regla académica. Nombra la clase del problema, no un código HTTP: la capa web
 * traduce {@link Kind} a estado (ADR-005), de modo que las reglas se prueban sin servidor.
 */
public final class AcademicException extends RuntimeException {
    private static final long serialVersionUID = 1L;

    public enum Kind { VALIDATION, UNAUTHENTICATED, FORBIDDEN, NOT_FOUND, CONFLICT, UNPROCESSABLE, UNAVAILABLE }

    private final transient Kind kind;
    private final String code;

    public AcademicException(Kind kind, String code, String message) {
        super(message);
        this.kind = kind;
        this.code = code;
    }

    public Kind kind() { return kind; }

    public String code() { return code; }
}
