# syntax=docker/dockerfile:1

FROM gradle:9.9.3-jdk25-noble AS builder

ARG APP_MODULE
WORKDIR /workspace

COPY gradlew gradle.properties settings.gradle.kts build.gradle.kts ./
COPY gradle gradle
COPY services/proto services/proto
COPY services/${APP_MODULE} services/${APP_MODULE}

RUN set -eu; \
    test -n "${APP_MODULE}"; \
    case "${APP_MODULE}" in \
      inventory|pricing|shipping|payment|user|order) ;; \
      *) echo "Unsupported APP_MODULE: ${APP_MODULE}" >&2; exit 1 ;; \
    esac; \
    chmod +x ./gradlew; \
    ./gradlew --no-daemon ":services:${APP_MODULE}:bootJar"; \
    boot_jar=""; \
    count=0; \
    for jar in "services/${APP_MODULE}/build/libs"/*.jar; do \
      [ -f "${jar}" ] || continue; \
      case "${jar}" in \
        *-plain.jar) continue ;; \
      esac; \
      boot_jar="${jar}"; \
      count=$((count + 1)); \
    done; \
    if [ "${count}" -ne 1 ]; then \
      echo "Expected exactly one executable boot jar for ${APP_MODULE}, found ${count}" >&2; \
      exit 1; \
    fi; \
    cp "${boot_jar}" /workspace/app.jar

FROM eclipse-temurin:25-jre-noble

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl ca-certificates \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system --gid 10001 app \
    && useradd --system --uid 10001 --gid app --home-dir /app --shell /usr/sbin/nologin app

WORKDIR /app

COPY --from=builder --chown=10001:10001 /workspace/app.jar /app/app.jar

ENV JAVA_TOOL_OPTIONS="-XX:ActiveProcessorCount=1 -XX:MaxRAMPercentage=50.0"

USER 10001:10001

ENTRYPOINT ["java", "-jar", "/app/app.jar"]
