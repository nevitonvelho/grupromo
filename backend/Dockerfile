# syntax=docker/dockerfile:1.7

# ---- build ----------------------------------------------------------------
FROM maven:3.9-eclipse-temurin-21-alpine AS build
WORKDIR /workspace
COPY pom.xml .
RUN --mount=type=cache,target=/root/.m2 mvn -q -B dependency:go-offline
COPY src ./src
RUN --mount=type=cache,target=/root/.m2 mvn -q -B -DskipTests package \
    && java -Djarmode=tools -jar target/grupix-backend.jar extract --layers --launcher --destination target/extracted

# ---- runtime --------------------------------------------------------------
FROM eclipse-temurin:21-jre-alpine
RUN addgroup -S grupix && adduser -S -G grupix -H grupix \
    && mkdir -p /data/uploads && chown grupix:grupix /data/uploads
WORKDIR /app
COPY --from=build /workspace/target/extracted/dependencies/ ./
COPY --from=build /workspace/target/extracted/spring-boot-loader/ ./
COPY --from=build /workspace/target/extracted/snapshot-dependencies/ ./
COPY --from=build /workspace/target/extracted/application/ ./
USER grupix
EXPOSE 8080
ENTRYPOINT ["java", "org.springframework.boot.loader.launch.JarLauncher"]
