FROM maven:3.9.11-eclipse-temurin-25 AS build
WORKDIR /workspace
COPY pom.xml .
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 mvn -B -DskipTests package

FROM eclipse-temurin:25-jre-alpine
WORKDIR /app
RUN addgroup -S sga && adduser -S sga -G sga
COPY --from=build /workspace/target/*.jar /app/service.jar
USER sga
EXPOSE 3000
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/service.jar"]
