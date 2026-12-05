# syntax=docker/dockerfile:1

FROM hashicorp/consul:2.1.1 AS consul

FROM envoyproxy/envoy:v1.40.2

COPY --from=consul --chmod=0755 /bin/consul /usr/local/bin/consul

USER envoy

ENTRYPOINT ["/usr/local/bin/consul", "connect", "envoy"]
