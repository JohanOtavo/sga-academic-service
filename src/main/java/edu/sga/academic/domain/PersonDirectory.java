package edu.sga.academic.domain;

import java.util.List;
import java.util.Map;

/** Puerto de salida hacia el servicio de personas. */
public interface PersonDirectory {
    /** @throws AcademicException NOT_FOUND si la persona no existe, UNAVAILABLE si no responde. */
    Person person(long personId);

    /** Nombres por identificador; los que no se encuentren simplemente no aparecen. */
    Map<String, String> namesOf(List<String> personIds);

    record Person(long id, String status, String category, String firstNames, String lastNames) {
        public boolean activeStudent() { return "ACTIVO".equals(status) && "ESTUDIANTE".equals(category); }

        public boolean activeTeacher() { return "ACTIVO".equals(status) && "DOCENTE".equals(category); }

        public String displayName() { return (firstNames + " " + lastNames).trim(); }
    }
}
