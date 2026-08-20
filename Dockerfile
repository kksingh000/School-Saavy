# =============================================================================
# SchoolSaavy API — multi-stage build
# =============================================================================
# Unlike the Laravel Dockerfile, this image does NOT run migrations or seeders
# from its CMD: Flyway runs inside the application at startup. Adding a separate
# migration step would double-apply.
# =============================================================================

# --- Stage 1: build ----------------------------------------------------------
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build

# Dependency layer, cached independently of source changes.
COPY pom.xml .
RUN mvn -B dependency:go-offline

COPY src ./src
# Integration tests need Docker, which is unavailable inside the build; CI runs
# `mvn verify` separately with a Docker daemon.
RUN mvn -B clean package -DskipTests

# --- Stage 2: runtime --------------------------------------------------------
FROM eclipse-temurin:21-jre-jammy
WORKDIR /app

# Run unprivileged.
RUN groupadd --system --gid 1001 schoolsaavy \
 && useradd --system --uid 1001 --gid schoolsaavy schoolsaavy

COPY --from=build /build/target/schoolsaavy-api-*.jar app.jar

# Local-disk storage when FILESYSTEM_DISK=local. Mount a volume in production,
# or set FILESYSTEM_DISK=s3.
RUN mkdir -p /app/storage/app && chown -R schoolsaavy:schoolsaavy /app

USER schoolsaavy
EXPOSE 8000

# MaxRAMPercentage lets the JVM size its heap from the container's cgroup limit
# rather than the host's total memory.
ENV JAVA_OPTS="-XX:MaxRAMPercentage=75.0 -XX:+UseG1GC -Djava.security.egd=file:/dev/./urandom"

HEALTHCHECK --interval=30s --timeout=5s --start-period=60s --retries=3 \
    CMD curl -fsS http://localhost:8000/actuator/health/readiness || exit 1

ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /app/app.jar"]
