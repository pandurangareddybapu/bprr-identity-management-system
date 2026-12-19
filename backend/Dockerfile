# syntax=docker/dockerfile:1.7
# Build stage: compiles, runs unit tests (integration tests run in CI with Testcontainers) and extracts layers.
FROM maven:3.9-eclipse-temurin-25 AS build
WORKDIR /src
COPY pom.xml .
RUN --mount=type=cache,target=/root/.m2 mvn -B -q dependency:go-offline
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 mvn -B -q package -DskipITs \
 && java -Djarmode=tools -jar target/iam-platform-*.jar extract --layers --launcher --destination /extracted

# Runtime stage: JRE only, non-root, read-only root filesystem compatible.
FROM eclipse-temurin:25-jre-noble
RUN groupadd --system --gid 10001 bprr && useradd --system --uid 10001 --gid bprr --home /app bprr
WORKDIR /app
COPY --from=build --chown=bprr:bprr /extracted/dependencies/ ./
COPY --from=build --chown=bprr:bprr /extracted/spring-boot-loader/ ./
COPY --from=build --chown=bprr:bprr /extracted/snapshot-dependencies/ ./
COPY --from=build --chown=bprr:bprr /extracted/application/ ./
USER 10001:10001
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75 -XX:+ExitOnOutOfMemoryError -Djava.io.tmpdir=/tmp"
EXPOSE 8080 8081
HEALTHCHECK NONE
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
