package edu.sga.academic;

import edu.sga.academic.domain.AcademicException;
import edu.sga.academic.domain.AcademicException.Kind;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

/**
 * Identidad del llamante según las cabeceras que pone el gateway, que es el único que valida la
 * sesión y que borra estas cabeceras si venían de fuera antes de escribirlas él mismo.
 */
@Component
public class RequestSecurity {
    public void requireRole(HttpServletRequest request, String role) {
        if (!role.equals(request.getHeader("X-SGA-Authorized-Role"))) {
            throw new AcademicException(Kind.FORBIDDEN, "ROLE_REQUIRED",
                    "No tienes permiso para esta operación.");
        }
    }

    /** Persona autenticada. Sin ella no se puede saber de quién son los cursos ni las notas. */
    public long authorizedPerson(HttpServletRequest request) {
        try {
            return Long.parseLong(request.getHeader("X-SGA-Authorized-Person"));
        } catch (RuntimeException missing) {
            throw new AcademicException(Kind.UNAUTHENTICATED, "SESSION_REQUIRED",
                    "La sesión no identifica una persona válida.");
        }
    }
}
