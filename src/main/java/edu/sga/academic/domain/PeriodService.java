package edu.sga.academic.domain;

import edu.sga.academic.domain.AcademicException.Kind;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;

/** Reglas de los períodos académicos: un solo período activo y cierre con notas completas. */
@Service
public class PeriodService {
    /** Tope de filas devueltas: evita que el listado crezca sin límite con los años (RNF-07). */
    public static final int MAX_PERIODS = 200;

    private final PeriodRepository periods;
    private final EnrollmentRepository enrollments;

    public PeriodService(PeriodRepository periods, EnrollmentRepository enrollments) {
        this.periods = periods;
        this.enrollments = enrollments;
    }

    public List<Period> list(String status) {
        boolean known = status != null && AcademicValidation.PERIOD_STATUSES.contains(status);
        return periods.listing(known ? status : null, MAX_PERIODS);
    }

    public Period get(long periodId) {
        return periods.findById(periodId)
                .orElseThrow(() -> new AcademicException(Kind.NOT_FOUND, "PERIOD_NOT_FOUND",
                        "No se encontró el período."));
    }

    public Period create(Map<String, Object> body) {
        return get(periods.create(AcademicValidation.periodDraft(body)));
    }

    public Period update(long periodId, Map<String, Object> body) {
        if (!periods.update(periodId, AcademicValidation.periodDraft(body))) {
            throw new AcademicException(Kind.NOT_FOUND, "PERIOD_NOT_FOUND", "No se encontró el período.");
        }
        return get(periodId);
    }

    /**
     * Cambia el estado. Solo un período puede estar activo a la vez (RN-04), y cerrar uno exige
     * que todas sus matrículas activas tengan cortes y notas completas (RN-12).
     */
    public Period changeStatus(long periodId, Object rawStatus) {
        String status = AcademicValidation.periodStatus(rawStatus);
        Period current = get(periodId);
        periods.lockPeriodInvariant();
        if ("ACTIVO".equals(status) && periods.countOtherActive(periodId) > 0) {
            throw new AcademicException(Kind.CONFLICT, "ACTIVE_PERIOD_EXISTS",
                    "Cierra el período activo antes de activar otro.");
        }
        if ("CERRADO".equals(status) && !current.closed()) close(periodId);
        periods.updateStatus(periodId, status);
        return get(periodId);
    }

    private void close(long periodId) {
        if (enrollments.countIncompleteInPeriod(periodId) > 0) {
            throw new AcademicException(Kind.CONFLICT, "GRADES_INCOMPLETE",
                    "No se puede cerrar: hay matrículas activas con cortes o notas pendientes.");
        }
        enrollments.finalizeGradesOfPeriod(periodId);
    }
}
