# syntax=docker/dockerfile:1.7
FROM eclipse-temurin:25-jre-noble

RUN apt-get update \
    && apt-get upgrade -y --no-install-recommends \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --gid 10001 appuser \
    && useradd --uid 10001 --gid 10001 --shell /usr/sbin/nologin --create-home appuser

WORKDIR /app
COPY --chown=appuser:appuser backend/benchmark-runner/build/libs/benchmark-runner-*.jar /app/app.jar

USER 10001:10001

ENTRYPOINT ["java", "-Xms1024m", "-Xmx1024m", "-XX:+AlwaysPreTouch", "-XX:+UseG1GC", "-XX:MaxGCPauseMillis=100", "-jar", "/app/app.jar"]
