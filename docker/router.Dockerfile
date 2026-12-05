# syntax=docker/dockerfile:1

FROM ghcr.io/wundergraph/cosmo/router:0.382.0 AS cosmo

# The stock distroless image has neither /bin/sh nor curl for the Compose CMD-SHELL probe.
FROM debian:trixie-slim

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl ca-certificates \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd --system --gid 10001 app \
    && useradd --system --uid 10001 --gid app --home-dir /app --shell /usr/sbin/nologin app

WORKDIR /app

COPY --from=cosmo /router /usr/local/bin/router
COPY router/config.yaml router/router.json ./

ENV CONFIG_PATH=/app/config.yaml

USER 10001:10001

ENTRYPOINT ["/usr/local/bin/router"]
