# sga-academic-service

Servicio independiente Spring Boot 4.2 / Java 25.

- API versionada bajo /v1 y base PostgreSQL de propiedad exclusiva del servicio.
- Migraciones Flyway en src/main/resources/db/migration.
- Health checks en /health/live y /health/ready.
- Arranque local: docker build -t sga-academic-service:local ..

