# sga-academic-service

Servicio independiente Spring Boot 4.2 / Java 25.

- API versionada bajo /v1 y base PostgreSQL de propiedad exclusiva del servicio.
- Migraciones Flyway en src/main/resources/db/migration.
- Health checks en /health/live y /health/ready.
- Períodos, cursos, cupos, asignación de docentes y matrículas con historial.
- La matrícula valida persona activa, categoría, período y curso disponible, duplicados, cupo y el
  límite de siete cursos por período. Los cambios de cupo y matrícula se confirman en una transacción.
- Consulta los datos de personas mediante su API interna autenticada; no comparte ni consulta su base.
- Arranque desde `fase6-implementacion/`: `docker compose --env-file .env -f infra/compose.spring.yaml up --build -d`.

