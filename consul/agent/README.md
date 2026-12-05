# Local Consul Agent Config (`10.77.0.0/24` Bridge)

Plain HCL config for the local Docker Compose Consul dev server (`server.hcl`) and the eight parent + Connect sidecar service registrations. Shared L7 policy (`service-defaults`, `service-intentions`, `service-resolver`, `service-splitter`, `service-router`) lives separately in `consul/entries/`.

## Fixed Bridge Addressing (`10.77.0.0/24`)

| IP | Service ID | Service Name | App Port | Sidecar / Readiness | Loopback Upstreams (`127.0.0.1`) |
|---|---|---|---|---|---|
| `10.77.0.10` | — | `consul` | `8500` HTTP, `8502` gRPC | — | — |
| `10.77.0.15` | `graphql-router` | `graphql-router` | `3002` | `:21000` / `:21500/health` → `:3002` | `user-service:9190`, `order-service:9195` |
| `10.77.0.20` | `order-service` | `order-service` | `8080` | `:21000` / `:21500/actuator/health/readiness` → `:8080` | `inventory:9191`, `pricing:9192`, `shipping:9193`, `payment:9194` |
| `10.77.0.21` | `inventory-service` | `inventory-service` | `9090` | `:21000` / `:21500/actuator/health/readiness` → `:8080` | — |
| `10.77.0.22` | `pricing-v1` | `pricing-service` (`meta.version=v1`) | `9090` | `:21000` / `:21500/actuator/health/readiness` → `:8080` | diagnostic: `inventory:9191`, `payment:9194` |
| `10.77.0.23` | `pricing-v2` | `pricing-service` (`meta.version=v2`) | `9090` | `:21000` / `:21500/actuator/health/readiness` → `:8080` | — |
| `10.77.0.24` | `shipping-service` | `shipping-service` | `9090` | `:21000` / `:21500/actuator/health/readiness` → `:8080` | `inventory:9191`; diagnostic: `payment:9194` |
| `10.77.0.25` | `payment-service` | `payment-service` | `9090` | `:21000` / `:21500/actuator/health/readiness` → `:8080` | — |
| `10.77.0.26` | `user-service` | `user-service` | `8080` | `:21000` / `:21500/actuator/health/readiness` → `:8080` | — |

## Expected Runtime Invocation

```bash
# Consul dev server (on 10.77.0.10, mounting ./consul/agent:/consul/agent:ro)
consul agent -dev -config-dir=/consul/agent

# Envoy sidecar image built from docker/envoy.Dockerfile (sharing target app network namespace)
# Entrypoint is: ["/usr/local/bin/consul", "connect", "envoy"] (non-root user: envoy)
-sidecar-for=<parent-id> \
  -http-addr=http://10.77.0.10:8500 \
  -grpc-addr=http://10.77.0.10:8502 \
  -admin-bind=127.0.0.1:19000
```

## Static Validation

```bash
# Native Consul CLI (same version as the mesh)
consul validate consul/agent

# Docker alternative (stock image entrypoint user)
docker run --rm \
  -v "$PWD/consul/agent:/consul/agent:ro" \
  hashicorp/consul:2.1.1 validate /consul/agent
```

The Docker mount deliberately avoids `/consul/config`: the stock `hashicorp/consul` entrypoint tries to `chown` that path, which fails on a read-only bind mount.
