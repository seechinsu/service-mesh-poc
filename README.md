# Service Mesh POC — HashiCorp Consul + Envoy + Spring Boot gRPC + Federated GraphQL + AWS ECS

> **Status:** Planning complete — this initial commit contains the repository overview (`README.md`) and the full reviewed implementation plan ([`.opencode/plans/service-mesh-poc.md`](./.opencode/plans/service-mesh-poc.md)). Application, Terraform, and demo scripts have not been generated yet.

An executable proof of concept demonstrating a **true sidecar service mesh** with **HashiCorp Consul + Envoy**, **zero mesh libraries in application code**, **Apollo Federation v2 GraphQL** via **WunderGraph Cosmo Router**, **east–west gRPC**, a **React + Bun + `urql`** visualizer, **Docker Compose** for fast local verification, and **AWS ECS Fargate + S3/CloudFront** via Terraform.

---

## What This POC Proves

Without changing Java code or restarting services, Consul + Envoy controls:

1. **Zero-Trust Identity & Automatic mTLS:** Every service binds strictly to `127.0.0.1` and receives Consul-issued SPIFFE X.509 leaf certificates (`spiffe://.../svc/<name>`). Direct container-to-container bypass is refused; TLS connections without a valid client certificate are rejected.
2. **Fine-Grained L4 & L7 Authorization (Intentions):** Default-deny across the mesh, gRPC method-level L7 RBAC (`order-service` allowed on `InventoryService/GetStock`, blocked on `InventoryService/DeleteStock` with `PERMISSION_DENIED`), a 2-hop east–west chain (`order → shipping → inventory`), and a strict zero-trust vault (`payment-service` reachable **only** from `order-service`).
3. **Federated GraphQL Over a Mesh:** **WunderGraph Cosmo Router** composes two independent **Netflix DGS** subgraphs (`user-service` + `order-service`) over Consul mTLS into a single `/api/graphql` endpoint for a **React + `urql` + `graphql-codegen`** frontend.
4. **HTTP/2 Per-RPC Canary Splitting & Metadata Routing:** `order-service` reuses a single persistent gRPC channel to `pricing-service`; Envoy splits individual HTTP/2 RPCs **80/20** between `pricing-v1` and `pricing-v2` and routes `X-Canary: true` (`x-canary: true`) 100% to `v2`.
5. **Proxy-Owned Resilience:** Envoy transparently retries transient gRPC `UNAVAILABLE` faults (`NumRetries = 1`) and enforces route timeouts (`DEADLINE_EXCEEDED` at ~2s before a 5s backend completes)—with zero client-side retry libraries in Java.
6. **Consistent 1-vCPU App Footprint:** Every Spring Boot container is strictly capped at **1 vCPU** (`cpus: "1.0"` locally; Fargate task `cpu = 1024`, `memory = 2048` MiB with `-XX:ActiveProcessorCount=1`).

---

## Architecture Diagrams

### 1. Local Docker Compose (Inner Loop)

```mermaid
flowchart TB
    browser["Host Browser / ./demo CLI<br/>UI http://127.0.0.1:3000 · Consul UI http://127.0.0.1:8500"]

    subgraph bridge["Docker Compose Bridge (10.77.0.0/24)"]
        subgraph cp["Control Plane (not on data path)"]
            consul["consul 2.1.1 (10.77.0.10)<br/>HTTP :8500 · gRPC xDS :8502<br/>Connect CA, Intentions, Discovery Chain"]
            init["mesh-init (one-shot)<br/>writes baseline HCL config entries"]
            init -.->|"consul config write"| consul
        end

        subgraph ns_router["graphql-router namespace (10.77.0.15)"]
            fe["frontend (Bun-built React + urql SPA)<br/>127.0.0.1:3000 + /api/graphql proxy"]
            cosmo["Cosmo Router 0.382.0 (static router.json)<br/>127.0.0.1:3002/api/graphql"]
            router_envoy["router-envoy 1.40.2<br/>upstreams: :9190 user · :9195 order"]
            fe -->|"POST /api/graphql 127.0.0.1:3002"| cosmo
            cosmo -->|"HTTP 127.0.0.1:9190 / :9195"| router_envoy
        end

        subgraph ns_user["user namespace (10.77.0.26, 1.0 CPU)"]
            user_envoy["user-envoy :21000 (allow: graphql-router only)"]
            user_app["user-service (Boot 4.2 + DGS 12.2)<br/>GraphQL subgraph 127.0.0.1:8080"]
            user_envoy -->|"HTTP :8080"| user_app
        end

        subgraph ns_order["order namespace (10.77.0.20, 1.0 CPU)"]
            order_envoy["order-envoy :21000<br/>upstreams: :9191 inv · :9192 price · :9193 ship · :9194 pay"]
            order_app["order-service (Boot 4.2 + DGS 12.2 + gRPC client)<br/>GraphQL subgraph 127.0.0.1:8080"]
            order_envoy -->|"HTTP :8080"| order_app
            order_app -->|"gRPC HTTP/2 127.0.0.1:9191-9194"| order_envoy
        end

        subgraph ns_inv["inventory namespace (10.77.0.21, 1.0 CPU)"]
            inv_envoy["inventory-envoy :21000 (mTLS + gRPC L7 RBAC)"]
            inv_app["inventory-service (gRPC :9090 · health :8080)"]
            inv_envoy -->|"gRPC :9090"| inv_app
        end

        subgraph ns_p1["pricing-v1 namespace (10.77.0.22, 1.0 CPU, version=v1)"]
            p1_envoy["pricing-v1-envoy :21000 (test: :9191 inv, :9194 pay)"]
            p1_app["pricing-service v1 (gRPC :9090 · health :8080)"]
            p1_envoy -->|"gRPC :9090"| p1_app
        end

        subgraph ns_p2["pricing-v2 namespace (10.77.0.23, 1.0 CPU, version=v2)"]
            p2_envoy["pricing-v2-envoy :21000"]
            p2_app["pricing-service v2 (gRPC :9090 · health :8080)"]
            p2_envoy -->|"gRPC :9090"| p2_app
        end

        subgraph ns_ship["shipping namespace (10.77.0.24, 1.0 CPU)"]
            ship_envoy["shipping-envoy :21000 (:9191 inv · test :9194 pay)"]
            ship_app["shipping-service (gRPC :9090 · health :8080)"]
            ship_envoy -->|"gRPC :9090"| ship_app
            ship_app -->|"gRPC :9191"| ship_envoy
        end

        subgraph ns_pay["payment namespace (10.77.0.25, 1.0 CPU)"]
            pay_envoy["payment-envoy :21000 (vault: order only)"]
            pay_app["payment-service (gRPC :9090 · health :8080)"]
            pay_envoy -->|"gRPC :9090"| pay_app
        end
    end

    browser -->|"HTTP :3000"| fe
    browser -.->|"UI/API :8500"| consul
    consul -.->|"xDS :8502 + SPIFFE certs + :21500 health checks"| router_envoy
    consul -.->|"xDS + certs + checks"| order_envoy
    consul -.->|"xDS + certs + checks"| user_envoy

    router_envoy ==>|"mTLS HTTP Federation subgraph"| user_envoy
    router_envoy ==>|"mTLS HTTP Federation subgraph"| order_envoy
    order_envoy ==>|"mTLS gRPC: GetStock allow · DeleteStock RBAC deny"| inv_envoy
    order_envoy ==>|"mTLS gRPC: 80% per-RPC split · retry & slow pinned"| p1_envoy
    order_envoy ==>|"mTLS gRPC: 20% per-RPC split · x-canary: true"| p2_envoy
    order_envoy ==>|"mTLS gRPC: GetShippingQuote"| ship_envoy
    order_envoy ==>|"mTLS gRPC: AuthorizePayment"| pay_envoy
    ship_envoy ==>|"mTLS gRPC 2-hop: GetStock"| inv_envoy
    ship_envoy -.->|"mTLS gRPC (denied by wildcard deny)"| pay_envoy
    p1_envoy -.->|"mTLS gRPC (denied by wildcard deny)"| inv_envoy
```

### 2. AWS ECS Fargate + Consul + Cosmo + S3/CloudFront

```mermaid
flowchart TB
    user["User Browser / Operator CLI"]

    subgraph edge["AWS Global Edge & Static Hosting"]
        cf["Amazon CloudFront (HTTPS)<br/>/* to S3 OAC · /api/* to ALB (POST + CachingDisabled + AllViewerExceptHostHeader)"]
        s3["Amazon S3 (Private Bucket, OAC)<br/>Bun-built React 19 + urql + graphql-codegen SPA"]
        cf -->|"OAC REST GET /*"| s3
    end

    ecr["Amazon ECR<br/>6 Java 25 images + Cosmo Router config image"]
    sm["AWS Secrets Manager<br/>Consul CA cert + ACL bootstrap token"]

    subgraph vpc["AWS VPC (Public Subnets: ALB + NAT · Private Subnets: ECS Fargate)"]
        alb["AWS Application Load Balancer<br/>target :8443 · health /health"]

        subgraph ecs_cp["Consul Control Plane on Fargate (Private Subnets)"]
            c_srv["consul dev-server 2.1.1 (TLS + ACLs, default_policy=deny)<br/>HTTPS :8501 · gRPC TLS :8503 · Cloud Map DNS"]
            c_ctrl["consul-ecs controller v0.11.0<br/>IAM task role to Consul ACL tokens"]
            c_ctrl -.->|"ACL auth sync :8501"| c_srv
        end

        subgraph gw_task["ECS Task: api-gateway (gateway-task, dataplane 2.1.1 / Envoy 1.40.2)"]
            gw_dp["Consul API Gateway<br/>listener :8443 · /api/graphql route to graphql-router"]
        end

        subgraph t_router["ECS Task: graphql-router (Fargate 0.5 vCPU / 1024 MiB)"]
            e_cosmo["Cosmo Router 0.382.0 (127.0.0.1:3002/api/graphql)"]
            e_router_dp["consul-dataplane 2.1.1 + health-sync"]
            e_router_dp -->|"HTTP :3002"| e_cosmo
            e_cosmo -->|"HTTP :9190 / :9195"| e_router_dp
        end

        subgraph t_user["ECS Task: user-service (Fargate 1 vCPU / 2048 MiB)"]
            e_user_dp["consul-dataplane (mTLS) + health-sync"]
            e_user_app["user-service (DGS 12.2 subgraph :8080)"]
            e_user_dp -->|"HTTP :8080"| e_user_app
        end

        subgraph t_order["ECS Task: order-service (Fargate 1 vCPU / 2048 MiB)"]
            e_order_dp["consul-dataplane (mTLS) + health-sync"]
            e_order_app["order-service (DGS 12.2 subgraph :8080 + gRPC client)"]
            e_order_dp -->|"HTTP :8080"| e_order_app
            e_order_app -->|"gRPC :9191-9194"| e_order_dp
        end

        subgraph t_inv["ECS Task: inventory-service (Fargate 1 vCPU / 2048 MiB)"]
            e_inv_dp["consul-dataplane (mTLS + gRPC L7 RBAC) + health-sync"]
            e_inv_app["inventory-service (gRPC :9090 · health :8080)"]
            e_inv_dp -->|"gRPC :9090"| e_inv_app
        end

        subgraph t_p1["ECS Task: pricing-v1 (Fargate 1 vCPU / 2048 MiB, version=v1)"]
            e_p1_dp["consul-dataplane (mTLS) + health-sync"]
            e_p1_app["pricing-service v1 (gRPC :9090 · health :8080)"]
            e_p1_dp -->|"gRPC :9090"| e_p1_app
        end

        subgraph t_p2["ECS Task: pricing-v2 (Fargate 1 vCPU / 2048 MiB, version=v2)"]
            e_p2_dp["consul-dataplane (mTLS) + health-sync"]
            e_p2_app["pricing-service v2 (gRPC :9090 · health :8080)"]
            e_p2_dp -->|"gRPC :9090"| e_p2_app
        end

        subgraph t_ship["ECS Task: shipping-service (Fargate 1 vCPU / 2048 MiB)"]
            e_ship_dp["consul-dataplane (mTLS) + health-sync"]
            e_ship_app["shipping-service (gRPC :9090 · health :8080)"]
            e_ship_dp -->|"gRPC :9090"| e_ship_app
            e_ship_app -->|"gRPC :9191"| e_ship_dp
        end

        subgraph t_pay["ECS Task: payment-service (Fargate 1 vCPU / 2048 MiB)"]
            e_pay_dp["consul-dataplane (vault: order only) + health-sync"]
            e_pay_app["payment-service (gRPC :9090 · health :8080)"]
            e_pay_dp -->|"gRPC :9090"| e_pay_app
        end
    end

    user -->|"HTTPS UI & POST /api/graphql"| cf
    user -.->|"ECS Exec: consul config write + Envoy probes"| c_srv
    cf -->|"POST /api/graphql (X-Canary, X-Demo-Id, X-Fail-First)"| alb
    alb -->|"HTTP :8443"| gw_dp
    gw_dp ==>|"mTLS HTTP (api-gateway to graphql-router)"| e_router_dp

    sm -.->|"CA + token secrets"| c_srv
    sm -.->|"bootstrap token"| c_ctrl
    ecr -.->|"pull images"| t_order

    c_srv -.->|"xDS TLS :8503 + SPIFFE certs"| gw_dp
    c_srv -.->|"xDS TLS :8503 + SPIFFE certs"| e_router_dp
    c_srv -.->|"xDS TLS :8503 + SPIFFE certs"| e_order_dp

    e_router_dp ==>|"mTLS HTTP subgraph"| e_user_dp
    e_router_dp ==>|"mTLS HTTP subgraph"| e_order_dp
    e_order_dp ==>|"mTLS gRPC: GetStock allow · DeleteStock deny"| e_inv_dp
    e_order_dp ==>|"mTLS gRPC: 80% split · retry & slow pinned"| e_p1_dp
    e_order_dp ==>|"mTLS gRPC: 20% split · x-canary: true"| e_p2_dp
    e_order_dp ==>|"mTLS gRPC: GetShippingQuote"| e_ship_dp
    e_order_dp ==>|"mTLS gRPC: AuthorizePayment"| e_pay_dp
    e_ship_dp ==>|"mTLS gRPC 2-hop: GetStock"| e_inv_dp
    e_ship_dp -.->|"mTLS gRPC (denied by default_policy=deny)"| e_pay_dp
```

---

## Verified Technology Stack

| Component | Locked Version / Image | Notes |
|---|---|---|
| **Java** | **Java 25 LTS** (`eclipse-temurin:25-jre-noble`) | Native `amd64` / `arm64`; `curl` installed in `docker/app.Dockerfile` |
| **Gradle** | **`9.9.3`** (`gradle:9.9.3-jdk25-noble`, Kotlin DSL) | Multi-project build with `gradle/libs.versions.toml` |
| **Spring Boot & gRPC** | **`4.2.0`** (`spring-boot-starter-grpc-server`/`-client`, `com.google.protobuf` `0.10.1`) | First-party gRPC starters + Boot-managed Protobuf `4.36.2` / gRPC `1.84.1` |
| **GraphQL Subgraphs** | **Netflix DGS `12.2.0`** + **DGS Codegen `8.9.0`** | Built atop Spring GraphQL `2.1.0` + GraphQL Java `26.1` + Jackson 3 |
| **GraphQL Router** | **WunderGraph Cosmo Router `0.382.0`** + **`wgc@0.136.2`** | Apache 2.0 Go binary; offline static `router.json` composition (no SaaS account) |
| **Frontend** | **Bun `1.4.5`**, **React `19.3.1`**, **Vite `8.4.1`**, **Tailwind `4.3.5`**, **`urql` `5.0.5`**, **`@graphql-codegen/cli` `8.0.0`** | Hosted locally on `:3000` and on AWS via private S3 + CloudFront OAC |
| **Service Mesh** | **Consul `2.1.1`**, **Consul Dataplane `2.1.1`**, **Envoy `v1.40.2`** | Exact Envoy `1.40.2` parity between Compose sidecars and ECS Dataplane |
| **AWS Infrastructure** | **Terraform `>= 1.10`** (`1.17.3`), **`hashicorp/consul-ecs/aws` `v0.11.0`**, **`hashicorp/aws` `~> 6.0`** | Fargate `cpu = 1024` / `memory = 2048` per Java task; TLS + ACLs (`default_policy = "deny"`) |

---

## Services Overview

| Service | Protocol (Consul) | Listen Address | Role in Demo |
|---|---|---|---|
| `graphql-router` | `http` | `127.0.0.1:3002` | Cosmo Router exposing `/api/graphql` over `user-service` + `order-service` subgraphs |
| `user-service` | `http` | `127.0.0.1:8080` | DGS Federation v2 subgraph owning `User @key(fields: "id")` (`STANDARD` / `CANARY`) |
| `order-service` | `http` (in) / `grpc` (out) | `127.0.0.1:8080` | DGS Federation v2 subgraph extending `User` with `quote`; persistent gRPC client to 4 backends |
| `inventory-service` | `grpc` | `127.0.0.1:9090` (`:8080` health) | `GetStock` allowed (`order`, `shipping`); `DeleteStock` blocked by Envoy L7 RBAC |
| `pricing-service` (`v1`, `v2`) | `grpc` | `127.0.0.1:9090` (`:8080` health) | 80/20 HTTP/2 per-RPC canary split, `x-canary: true` routing, `UNAVAILABLE` retry & 2s timeout |
| `shipping-service` | `grpc` | `127.0.0.1:9090` (`:8080` health) | Calls `inventory-service` over gRPC (`order → shipping → inventory` 2-hop mTLS chain) |
| `payment-service` | `grpc` | `127.0.0.1:9090` (`:8080` health) | Strict zero-trust vault reachable **only** by `order-service` |

---

## Implementation Plan & Planned Workflow

See [`.opencode/plans/service-mesh-poc.md`](./.opencode/plans/service-mesh-poc.md) for the complete 8-step implementation and verification plan.

Once implemented, the repo will provide:

```bash
# Local Docker Compose loop (requires Docker Engine + Docker Compose v5.8.1 / v2.40.3+, bash, curl, jq, bun)
./demo doctor           # Verify host prerequisites
./demo compose-graph    # Compose Cosmo Router router.json + supergraph.graphql offline
./demo up               # Build and start local mesh + React visualizer (http://127.0.0.1:3000)
./demo verify           # Run security, HTTP/2 canary, and resilience assertions
./demo down             # Tear down local containers, volumes, and bridge network

# AWS ECS Fargate + CloudFront loop (run from an operator shell with AWS CLI, Session Manager plugin, and Terraform)
./demo doctor --ecs     # Verify AWS/Terraform prerequisites
./demo ecs deploy       # Provision VPC/ECS/Consul/ALB/CloudFront, push images & React SPA, apply Consul entries
./demo ecs verify       # Verify live mTLS, L7 intentions, canary splits, and retries on AWS Fargate
./demo ecs destroy      # Empty S3 bucket and destroy all billable AWS resources
```

---

## Security & Cost Notes

- **Control-plane boundary:** The React frontend only issues GraphQL queries/mutations to `/api/graphql` and never holds Consul ACL tokens or mutates Consul policy.
- **Local vs AWS security:** Local Compose uses Consul dev mode (`127.0.0.1:8500`, ACLs off, explicit wildcard deny) to demonstrate data-plane mTLS and L7 intentions. AWS ECS enables Consul TLS + ACLs (`default_policy = "deny"`) with IAM-backed auth via `consul-ecs` `controller`, though it still uses a single-node `dev-server` (non-HA, disposable POC).
- **AWS costs:** Running CloudFront, S3, ALB, NAT Gateway, and ~11 Fargate tasks incurs hourly AWS charges—always run `./demo ecs destroy` when finished.
