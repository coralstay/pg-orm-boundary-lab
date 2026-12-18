# syntax=docker/dockerfile:1.7
FROM eclipse-temurin:25-jre-noble

RUN groupadd --gid 10001 appuser \
    && useradd --uid 10001 --gid 10001 --shell /usr/sbin/nologin --create-home appuser

WORKDIR /app
COPY --chown=appuser:appuser backend/benchmark-api/build/libs/benchmark-api-*.jar /app/app.jar

USER 10001:10001
EXPOSE 8080

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75.0", "-jar", "/app/app.jar"]
