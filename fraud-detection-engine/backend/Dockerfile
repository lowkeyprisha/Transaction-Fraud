# Build stage: resolve dependencies in their own layer so source edits don't re-download the world.
FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /workspace
COPY pom.xml ./
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -DskipTests dependency:go-offline
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 mvn -B -q -DskipTests package

# Runtime stage: JRE only, non-root.
FROM eclipse-temurin:25-jre
RUN groupadd --system app && useradd --system --gid app --home-dir /app --shell /usr/sbin/nologin app
WORKDIR /app
COPY --from=build /workspace/target/fraud-engine.jar /app/app.jar
USER app
EXPOSE 8080
ENV JAVA_OPTS="-Xms512m -Xmx1536m -XX:+UseG1GC" \
    TZ=UTC
HEALTHCHECK --interval=10s --timeout=3s --start-period=60s --retries=12 \
  CMD curl -fsS http://localhost:8080/actuator/health/readiness > /dev/null || exit 1
ENTRYPOINT ["sh", "-c", "exec java -Duser.timezone=UTC $JAVA_OPTS -jar /app/app.jar"]
