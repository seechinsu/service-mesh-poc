# Core Consul gRPC + Federated GraphQL service mesh: local Docker Compose + AWS ECS Fargate + React/CloudFront POC

## Goal and definition of done

Target the private `seechinsu/service-mesh-poc` repository, not `duck-marketplace`. Build a **core Consul service mesh** proof of concept using **Java 25 LTS**, **Spring Boot `4.2.0`**, **Gradle `9.9.3`** (Kotlin DSL), **Netflix DGS `12.2.0`** (with DGS Codegen `8.9.0`) for **Apollo Federation v2 GraphQL subgraphs** composed by **WunderGraph Cosmo Router `0.382.0`**, **east–west gRPC** across four internal microservices, a **React + Bun + `urql` + `graphql-codegen`** interactive visualizer deployed to **Amazon S3 + CloudFront**, **Docker Compose** (fast local inner loop), and **AWS ECS Fargate** via Terraform (`hashicorp/consul-ecs/aws` `v0.11.0`, with ACLs, TLS, and Consul API Gateway behind an ALB). The exact same Spring Boot container images run unmodified in both environments with a **1 vCPU limit on every Spring Boot app**.

The audience should be able to answer—both via automated assertions and live in the React UI: *How does a federated GraphQL supergraph span independent services inside a zero-trust mesh? Who can call inventory and payment? How does Envoy load-balance HTTP/2 gRPC RPCs across canary versions? What happens when pricing fails or stalls?* Change Consul mesh configuration, not Java code, to change the answers.

- **Local loop (Docker Compose):** a fresh checkout with prerequisites supports `./demo up`, `./demo verify`, and `./demo down`, plus the live React visualizer at `http://127.0.0.1:3000`. `verify` prints expected vs. observed outcomes, fails nonzero on a mismatch, restores the baseline, and works twice in succession.
- **AWS ECS + CloudFront loop (Terraform):** `infra/ecs/` deploys the ECR-hosted Spring Boot images (`cpu = 1024`, `memory = 2048` per app task) and Cosmo Router onto AWS ECS Fargate with Consul `dev-server` (`tls = true`, `acls = true`), `controller`, `mesh-task`, and `gateway-task` (`kind = "api-gateway"`) behind an ALB, plus a private S3 bucket and CloudFront distribution (OAC) serving the Bun-built React SPA and routing `/api/graphql` to the ALB. From an operator shell with AWS/Terraform credentials, `./demo ecs deploy`, `./demo ecs verify`, and `./demo ecs destroy` prove every scenario end-to-end and tear down all billable resources cleanly.
- Deliver a single operator runbook (`README.md`) covering local Compose, AWS ECS + CloudFront, and manual CLI/curl checks. No GitHub push or publication is required to verify this plan locally; live `terraform apply` and AWS execution happen from the operator's admin shell (off-box).

## Architecture and decisions

### Verified version & compatibility matrix (as of Dec 2026)

| Component | Locked Version / Image | Support / LTS Status | Cross-Compatibility Notes |
|---|---|---|---|
| **Java** | **Java 25 LTS** (`eclipse-temurin:25-jre-noble`, OpenJDK `25.0.5.1` LTS) | Latest Java LTS (GA Sep 2025) | Supported by Gradle `9.9.3` (9.1+) and Spring Boot `4.2.0` (Java 17–27); native `amd64`/`arm64`. `docker/app.Dockerfile` installs `curl` + `ca-certificates` explicitly (absent in `25-jre-noble`). |
| **Gradle & Wrapper** | **`9.9.3`** (`gradle:9.9.3-jdk25-noble`, Kotlin DSL) | Latest stable Gradle 9.x | Satisfies Spring Boot `4.2.0` (`8.14+` / `9.x`) and matches DGS Codegen `8.9.0`'s own Gradle `9.9.3` build; native `amd64`/`arm64`. |
| **Spring Boot & gRPC** | **`4.2.0`** (Spring Framework `7.1.0`, Spring GraphQL `2.1.0`, GraphQL Java `26.1`, Protobuf `4.36.2`, gRPC `1.84.1`) | Latest GA (OSS through Dec 2027; no OSS LTS track) | Uses Boot 4 modular starters (`webmvc`, `actuator`, `grpc-server`, `grpc-client`) + `com.google.protobuf` Gradle plugin **`0.10.1`** (Gradle 9 compatible; glibc Noble matches Maven Central `linux-aarch_64` / `linux-x86_64` `protoc` binaries). |
| **Netflix DGS & Codegen** | **DGS `12.2.0`** (`graphql-dgs-platform-dependencies:12.2.0`, `dgs-starter`, `dgs-starter-test`) + **DGS Codegen `8.9.0`** (`com.netflix.dgs.codegen`) | Latest stable (Apache 2.0) | DGS `12.2.0` explicitly targets Spring Boot `4.2.0`, GraphQL Java `26+`, Spring GraphQL `2.1`, and Jackson 3; Codegen `8.9.0` updates to Gradle `9.9.3` + Jackson 3.3.0. |
| **GraphQL Federation Router** | **WunderGraph Cosmo Router `0.382.0`** (`ghcr.io/wundergraph/cosmo/router:0.382.0`) + **`wgc@0.136.2`** | Latest stable (Apache 2.0, Go) | Native `amd64`/`arm64`; offline static composition (`wgc@0.136.2 router compose -i graph.yaml -o router.json`, no SaaS required); propagates `X-Canary`, `X-Demo-Id`, `X-Fail-First`. |
| **Frontend (Bun + React + urql)** | **Bun `1.4.5`** (`oven/bun:1.4.5`), **React `19.3.1`**, **Vite `8.4.1`**, **Tailwind `4.3.5`**, **`urql` `5.0.5`**, **`@graphql-codegen/cli` `8.0.0`**, **`@graphql-codegen/client-preset` `7.0.1`** | Latest stable (MIT) | Native `amd64`/`arm64`; single `urql` client (`requestPolicy: 'network-only'` for live demos) typed against the composed supergraph SDL. Verify Codegen 8 under Bun 1.4.5 (or run Codegen via Node 22.18+ if needed). |
| **Consul (Server & CLI)** | **`hashicorp/consul:2.1.1`** | Latest CE (Consul LTS is Enterprise-only) | Shared across local Compose and ECS `dev-server`; native `amd64`/`arm64`. L7 `service-intentions` `Permissions.HTTP` verified in Consul `v2.1.1` CE source. |
| **Consul Dataplane (ECS)** | **`hashicorp/consul-dataplane:2.1.1`** | Matches Consul `2.1.1` | Verified binary bundles **Envoy `1.40.2`**; passed explicitly to `consul-ecs` v0.11.0 modules; native `amd64`/`arm64`. |
| **Envoy (Local Compose)** | **`envoyproxy/envoy:v1.40.2`** | Matches `consul-dataplane:2.1.1` & top entry in Consul `v2.1.1` `ENVOY_VERSIONS` | Exact Envoy `1.40.2` parity between local Compose and AWS ECS; native `amd64`/`arm64`. |
| **Consul-ECS Terraform** | **`hashicorp/consul-ecs/aws` `v0.11.0`** | Latest stable release | Overrides `2.1.0` image defaults to `2.1.1` (`consul_image`, `consul_dataplane_image`) for Compose/ECS parity. |
| **Terraform & AWS Provider** | **Terraform `>= 1.10, < 2.0`** (latest `1.17.3`), **`hashicorp/aws` `~> 6.0`** (latest `6.75.0`) | Latest stable | Native VPC/S3/CloudFront resources; validated at Step 7 (constrain to `~> 5.100` if any `consul-ecs` submodule hits a v6 schema change). |
| **Docker Compose CLI** | **`v5.8.1`** (or `v2.40.3+` on Compose v2 hosts) | Latest supported Compose CLI plugin | Compatible with Docker Engine 29.x (no scheduled jobs used). |

### Service mesh domain & protocol design (7 logical services / 8 mesh workloads)
- **North–South = Federated GraphQL (HTTP/JSON); East–West = Federation HTTP (Router → Subgraphs) + gRPC (Subgraph → Backends):**
  - **Zero mesh libraries in Java or Cosmo:** no Spring Cloud Consul, client-side load balancing, app TLS, policy, or retry libraries anywhere. Every service binds strictly to `127.0.0.1` and talks plaintext to its local Envoy upstream listeners; Envoy upgrades every inter-service hop to SPIFFE mTLS and enforces Consul intentions, splitting, retries, and timeouts.
  - **WunderGraph Cosmo Router (`graphql-router`):** listens on `127.0.0.1:3002` with `graphql_path: "/api/graphql"` (and `/health` readiness). Loads the statically composed `router.json` (built offline from `user-service` and `order-service` `.graphqls` files using `wgc@0.136.2`). Propagates `X-Canary`, `X-Demo-Id`, and `X-Fail-First` headers to subgraphs and routes strictly over local Envoy upstreams (`127.0.0.1:9190` → `user-service`, `127.0.0.1:9195` → `order-service`).
- **Six Java 25 + Spring Boot 4.2 microservices (seven runtime instances, every app strictly capped at 1 vCPU):**
  1. **`user-service`** *(DGS `12.2.0` + DGS Codegen `8.9.0` GraphQL Federation v2 subgraph, HTTP `127.0.0.1:8080`, Consul `Protocol = "http"`)*: owns `type User @key(fields: "id") { id: ID!, name: String!, tier: UserTier! }` (`STANDARD` | `CANARY`) and `Query.user(id)` / `Query.users`. Allowed caller: **only `graphql-router`**.
  2. **`order-service`** *(DGS `12.2.0` + DGS Codegen `8.9.0` GraphQL Federation v2 subgraph + `spring-boot-starter-grpc-client`, HTTP `127.0.0.1:8080`, Consul `Protocol = "http"`)*: extends `User @key(fields: "id")` via `@DgsEntityFetcher` + `@DgsData(parentType = "User", field = "quote")` so a **single federated GraphQL query** joins user profile (`user-service`) and live mesh quote (`order-service` → 4 gRPC backends). Also exposes `Query.quote`, `Query.priceOnly`, and `Mutation.deleteInventory`. Reads `@RequestHeader` (`X-Canary`, `X-Demo-Id`, `X-Fail-First`) and forwards lowercase gRPC metadata over **single persistent HTTP/2 `ManagedChannel`s** (`usePlaintext()`) to `127.0.0.1:9191` (`inventory`), `9192` (`pricing`), `9193` (`shipping`), and `9194` (`payment`). Maps gRPC errors (`PERMISSION_DENIED`, `UNAVAILABLE`, `DEADLINE_EXCEEDED`) into structured GraphQL `errors[].extensions` (`grpcStatus`, `service`, `attempt`, `latencyMs`). Allowed caller: **only `graphql-router`**.
  3. **`inventory-service`** *(gRPC `127.0.0.1:9090` + Actuator `127.0.0.1:8080`, Consul `Protocol = "grpc"`)*: `InventoryService/GetStock` (allowed for `order-service` and `shipping-service`) and harmless `InventoryService/DeleteStock` (blocked remotely by Envoy L7 RBAC `PERMISSION_DENIED`; succeeds only when invoked inside the `inventory` namespace).
  4. **`pricing-service` (`pricing-v1` + `pricing-v2`)** *(2 instances of 1 artifact, gRPC `127.0.0.1:9090` + Actuator `:8080`, Consul `Protocol = "grpc"`, `meta.version = v1|v2`)*: `GetPrice` (80/20 HTTP/2 per-RPC canary split + `x-canary: true` metadata routing to `v2`) plus `GetControlPrice`, `GetRetryPrice`, and `GetSlowPrice` (pinned to `v1` via Consul `service-router`) for deterministic `UNAVAILABLE` retry and 2s timeout vs 5s backend sleep proofs. `pricing-v1` includes test-only upstreams to `inventory-service` (`:9191`) and `payment-service` (`:9194`) to prove unauthorized identities are denied.
  5. **`shipping-service`** *(gRPC `127.0.0.1:9090` + Actuator `:8080`, Consul `Protocol = "grpc"`)*: `GetShippingQuote` calls `inventory-service` over gRPC (`127.0.0.1:9191`) for warehouse zone and weight—proving a **2-hop east–west mTLS gRPC chain (`order → shipping → inventory`)**. Includes a test-only upstream to `payment-service` (`:9194`) to prove lateral movement to `payment-service` is denied.
  6. **`payment-service`** *(gRPC `127.0.0.1:9090` + Actuator `:8080`, Consul `Protocol = "grpc"`)*: `AuthorizePayment` dry-run receipt acting as a **strict zero-trust vault**: ONLY `order-service` is authorized; `graphql-router`, `user-service`, `shipping-service`, and `pricing-v1` are all rejected by default-deny.
- **1 vCPU cap for every Spring Boot app:**
  - **AWS ECS Fargate:** container `cpu` is only a share weight on Fargate, while **task `cpu = 1024` (1 vCPU) is a hard ceiling**. Size all 7 Spring Boot tasks (`user`, `order`, `inventory`, `pricing-v1`, `pricing-v2`, `shipping`, `payment`) to `cpu = 1024`, `memory = 2048` MiB, container share weight `cpu = 768`, and `JAVA_TOOL_OPTIONS="-XX:ActiveProcessorCount=1 -XX:MaxRAMPercentage=50.0"`. Size the lightweight Go `graphql-router` task to `cpu = 512`, `memory = 1024` MiB.
  - **Local Docker Compose:** enforce `cpus: "1.0"`, `mem_limit: 512m`, and the same `JAVA_TOOL_OPTIONS` on all 7 Spring Boot containers (`cpus: "0.5"`, `mem_limit: 256m` on `graphql-router`).

### React + Bun + `urql` + `graphql-codegen` visualizer (`frontend/`) & S3/CloudFront delivery
- **Stack:** **Bun `1.4.5`**, **React `19.3.1`**, **Vite `8.4.1`**, **Tailwind `4.3.5`**, **`urql` `5.0.5`** (single client pointing at `/api/graphql` with `requestPolicy: 'network-only'` so live mesh responses are never masked by client cache), and **`@graphql-codegen/cli` `8.0.0` + `@graphql-codegen/client-preset` `7.0.1`** generating fully typed GraphQL operations directly from the composed `supergraph.graphql`.
- **Four interactive demo views:**
  1. **Federated Topology Map:** runs a single federated query (`user(id) { id name tier quote { ... } }`) joining `user-service` + `order-service` + 4 gRPC backends, visualizing every hop (`Cosmo → user`, `Cosmo → order → inventory / pricing / shipping→inventory / payment`) with live status badges, latency, and active `pricing` version.
  2. **HTTP/2 gRPC Canary Lab:** runs 50 `priceOnly` GraphQL queries over `order-service`'s persistent gRPC channel to `pricing-service`, plotting a live `v1` vs `v2` bar chart + an `X-Canary: true` toggle (or selecting a `CANARY`-tier user from `user-service`) confirming 100% `v2` hits.
  3. **Zero-Trust L7 RBAC Lab:** runs allowed federated `quote` vs `deleteInventory` mutation (showing Envoy L7 RBAC `PERMISSION_DENIED` in GraphQL `errors[].extensions`) + displays live status when the operator toggles Consul intentions via CLI.
  4. **Proxy Resilience Lab:** side-by-side triggers for `CONTROL` (`UNAVAILABLE`, attempt 1), `RETRY` (`OK`, attempt 2 after 1 transparent Envoy gRPC retry), and `SLOW` (`DEADLINE_EXCEEDED` at ~2s vs 5s backend sleep).
- **Strict control-plane boundary:** the browser ONLY sends GraphQL queries/mutations to `/api/graphql` (`graphql-router`); it **never** holds Consul ACL tokens or mutates Consul policy.
- **AWS Hosting (`infra/ecs/frontend.tf`):** private **Amazon S3** REST origin with **CloudFront OAC** (Block Public Access ON; no S3 website endpoint) for `/*` static SPA assets + `/api/*` ordered cache behavior pointing to the **AWS ALB** (Consul API Gateway → `graphql-router`) with `allowed_methods` including `POST`, managed `CachingDisabled` cache policy, and `AllViewerExceptHostHeader` origin request policy (forwarding `X-Canary`, `X-Demo-Id`, `X-Fail-First` over HTTPS with zero CORS issues).
- **Local Hosting (Docker Compose):** `frontend` static + reverse-proxy container runs in `network_mode: "service:graphql-router"` publishing `127.0.0.1:3000:3000` and proxying `/api/graphql` over `127.0.0.1:3002/api/graphql`—keeping `graphql-router` and all 7 Java apps 100% loopback-isolated!

### Architecture diagrams

#### 1. Local Docker Compose (inner-loop dev & verification)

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

#### 2. AWS ECS Fargate + Consul + Cosmo + S3/CloudFront (`infra/ecs/`, 1 vCPU task cap per Java app)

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

## Files to create in the target repo

| Area | Files and responsibilities |
|---|---|
| Gradle Build | `settings.gradle.kts`, `build.gradle.kts`, `gradle/libs.versions.toml` (version catalog: Boot `4.2.0`, DGS `12.2.0`, DGS Codegen `8.9.0`, Protobuf plugin `0.10.1`), `gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.properties` (`9.9.3`), `.gitignore`, `.dockerignore`, `docker/app.Dockerfile` (Gradle module build arg, installs `curl` on `eclipse-temurin:25-jre-noble`, non-root, `-XX:ActiveProcessorCount=1`) |
| Proto & Backend Apps | `services/proto/build.gradle.kts` + `src/main/proto/{inventory,pricing,shipping,payment}.proto`; `services/{user,order,inventory,pricing,shipping,payment}/build.gradle.kts` (`user` & `order`: DGS `12.2.0` + DGS Codegen `8.9.0` + `src/main/resources/schema/schema.graphqls`; `inventory`/`pricing`/`shipping`/`payment`: Boot 4.2 gRPC server/client) + unit/DGS/in-process gRPC tests |
| Cosmo Router | `router/graph.yaml` (points at `services/user` and `services/order` `.graphqls` SDLs + local Envoy upstream URLs `http://127.0.0.1:9190/graphql` and `http://127.0.0.1:9195/graphql`), `router/config.yaml` (Cosmo `graphql_path: "/api/graphql"`, `listen_addr: "127.0.0.1:3002"`, header propagation for `X-Canary`, `X-Demo-Id`, `X-Fail-First`), `router/compose-supergraph.sh` (runs `wgc@0.136.2 router compose` to generate `router/router.json` and `router/supergraph.graphql`), `docker/router.Dockerfile` (`ghcr.io/wundergraph/cosmo/router:0.382.0` packaging `config.yaml` + `router.json`) |
| React + Bun + urql Frontend | `frontend/{package.json,bun.lock,tsconfig.json,vite.config.ts,codegen.ts,index.html}`, `frontend/src/{main.tsx,App.tsx,graphql/client.ts,graphql/operations.ts,gql/*,components/{TopologyGraph,CanaryLab,SecurityLab,ResilienceLab}.tsx}`, `docker/frontend.Dockerfile` (`oven/bun:1.4.5` build + lightweight static/proxy server on `:3000`) |
| Local Compose | `compose.yaml` (`cpus: "1.0"` on all 7 Spring Boot apps, `cpus: "0.5"` on Cosmo Router, `frontend` on `127.0.0.1:3000`), `docker/envoy.Dockerfile` (`envoyproxy/envoy:v1.40.2` + `/bin/consul`), `consul/agent/server.hcl`, `consul/agent/{graphql-router,user,order,inventory,pricing-v1,pricing-v2,shipping,payment}.hcl` |
| Shared Mesh Policy | `consul/entries/*.hcl` (`service-defaults`: `http` on `graphql-router`/`user`/`order`, `grpc` on `inventory`/`pricing`/`shipping`/`payment`; wildcard deny; `graphql-router → {user,order}`; `order → {pricing,shipping,payment}`; `shipping → inventory` `GetStock`; `order → inventory` `GetStock` allow + all-path deny; pricing `service-resolver`/`service-splitter`/`service-router` with `RetryOn = ["unavailable", "connect-failure"]`); `consul/ecs/*.hcl` (`api-gateway`, `http-route` `/api/graphql` → `graphql-router`, gateway → `graphql-router` intention); `consul/scenarios/*.hcl`; `scripts/apply-baseline.sh` |
| AWS ECS & Frontend Terraform | `infra/ecs/{versions,variables,vpc,ecr,ecs_cluster,consul_control_plane,services,api_gateway,frontend,outputs}.tf` and `infra/ecs/terraform.tfvars.example` (`hashicorp/consul-ecs/aws` `v0.11.0`, `consul:2.1.1`, `consul-dataplane:2.1.1`, `cpu = 1024`/`memory = 2048` on all 7 Spring Boot tasks, `cpu = 512`/`memory = 1024` on `graphql-router`, private S3 + CloudFront OAC + `/api/*` ALB behavior) |
| Demo & Docs | Executable `demo` dispatcher for local (`doctor`, `compose-graph`, `up`, `security`, `traffic`, `resilience`, `verify`, `reset`, `down`) and AWS (`ecs push`, `ecs push-frontend`, `ecs deploy`, `ecs apply-config`, `ecs verify`, `ecs destroy`); `scripts/{preflight,wait,verify,ecs-consul,ecs-verify}.sh`; `README.md` with diagrams, local + AWS quick starts, actual transcripts, manual runbook, cost & teardown notes, and limitations |

## Ordered implementation steps (verify before proceeding)

1. **Establish the baseline, preflight, and Consul/Envoy gRPC compatibility gate.** Work in `/home/ubuntu/projects/service-mesh-poc`. Check origin, branch, status, and existing files before writing; never reinitialize or overwrite existing work. Add `.gitignore`, `.dockerignore`, and `./demo doctor` (checking Docker daemon, `docker compose` plugin `v5.8.1` / `v2.40.3+`, Buildx, Bash, `curl`, `jq`, and `bun`; plus `--ecs` mode checking `terraform`, `aws`, and `session-manager-plugin` for off-box AWS runs). Do not silently install host software; document installation steps.
   - **Verify:** `git remote get-url origin` points to `seechinsu/service-mesh-poc`; `./demo doctor` gives actionable errors on missing tools and passes on a prepared host. Confirm native `amd64`/`arm64` manifests and actual tool versions inside locked images (`consul 2.1.1`, `envoy 1.40.2`, `gradle 9.9.3`, `java 25`, `bun 1.4.5`, `cosmo/router 0.382.0`).
   - **Compatibility gate before Java work:** bring forward `docker/envoy.Dockerfile`, agent/registration HCL, and shared HTTP/gRPC config entries. In an isolated disposable bridge, run `consul validate`, start `hashicorp/consul:2.1.1`, apply all entries in dependency order, and run the combined **non-root** `envoyproxy/envoy:v1.40.2` sidecar for `inventory` without `-ignore-envoy-compatibility`. Inspect its *active* inbound xDS listener, gRPC RBAC filter, and loaded leaf cert via a one-shot Consul container sharing its namespace. Tear down the spike cleanly before proceeding; stop on HCL rejection, listener NACK, or version mismatch.

2. **Implement the Gradle 9.9.3 multi-project build, Protobuf contracts, and 6 Spring Boot 4.2 + Java 25 services (1-CPU defaults).**
   - **Root Gradle build (`gradle/libs.versions.toml`, `settings.gradle.kts`, `build.gradle.kts`):** pin Gradle wrapper `9.9.3`, Java 25 toolchain, Spring Boot `4.2.0`, Netflix DGS `12.2.0` (`graphql-dgs-platform-dependencies:12.2.0`, `dgs-starter`, `dgs-starter-test`), DGS Codegen `8.9.0` (`com.netflix.dgs.codegen`), and Protobuf Gradle plugin `0.10.1` (`com.google.protobuf`).
   - **`services/proto`:** `.proto` contracts (`inventory.InventoryService` with `GetStock`/`DeleteStock`; `pricing.PricingService` with `GetPrice`/`GetControlPrice`/`GetRetryPrice`/`GetSlowPrice`; `shipping.ShippingService` with `GetShippingQuote`; `payment.PaymentService` with `AuthorizePayment`) compiled via `com.google.protobuf` `0.10.1` (Boot 4.2 manages `protoc 4.36.2` and `protoc-gen-grpc-java 1.84.1` on glibc Noble `linux-aarch_64` / `linux-x86_64`).
   - **Four gRPC backends (`inventory`, `pricing`, `shipping`, `payment`):** bind gRPC strictly to `spring.grpc.server.address=127.0.0.1:9090` and Actuator readiness to `127.0.0.1:8080`:
     - `inventory`: `GetStock` returns stock, warehouse zone, and weight; harmless `DeleteStock` returns dry-run result *if reached*.
     - `pricing`: echoes `PRICING_VERSION=v1|v2`; `GetControlPrice`/`GetRetryPrice` read validated `x-demo-id` + `x-fail-first` gRPC metadata and return `Status.UNAVAILABLE` on attempt 1, `OK` (attempt 2) on the same instance via a bounded thread-safe counter; `GetSlowPrice` sleeps a fixed 5s in demo mode. Emit a structured log line per attempt with the demo ID.
     - `shipping`: `GetShippingQuote` calls `inventory` over plaintext gRPC (`127.0.0.1:9191`) to fetch warehouse/weight before calculating carrier/cost/days (proving 2-hop east–west mTLS gRPC).
     - `payment`: `AuthorizePayment` returns deterministic dry-run receipt (`AUTHORIZED`), relying solely on Envoy intentions for access control.
   - **Two DGS `12.2.0` Federation v2 subgraphs (`user-service`, `order-service`)** using **DGS Codegen `8.9.0`** (`generateJava` from `src/main/resources/schema/schema.graphqls`), binding HTTP strictly to `127.0.0.1:8080`:
     - `user-service`: owns `User @key(fields: "id")` (`id`, `name`, `tier: STANDARD|CANARY`) with `@DgsQuery` (`user`, `users`) and `@DgsEntityFetcher(name = "User")`.
     - `order-service`: extends `User @key(fields: "id")` with `@DgsEntityFetcher` + `@DgsData(parentType = "User", field = "quote")`, plus `@DgsQuery` (`quote`, `priceOnly`) and `@DgsMutation` (`deleteInventory`). Uses `@RequestHeader` to read `X-Canary`, `X-Demo-Id`, `X-Fail-First` (auto-applying `x-canary: true` if explicitly requested), forwards lowercase gRPC metadata over single persistent HTTP/2 `ManagedChannel`s (`127.0.0.1:9191..9194`, per-call deadline `8s`, zero client-side retries), logs demo ID once per pricing call, and maps gRPC `StatusRuntimeException` into structured GraphQL `errors[].extensions` (`grpcStatus`, `service`, `attempt`, `latencyMs`) via a custom `DataFetcherExceptionHandler`.
   - All 6 runtime images use non-root `eclipse-temurin:25-jre-noble` with `curl` + `ca-certificates` installed in `docker/app.Dockerfile` and `JAVA_TOOL_OPTIONS="-XX:ActiveProcessorCount=1 -XX:MaxRAMPercentage=50.0"`.
   - **Verify:** containerized Gradle (`gradle:9.9.3-jdk25-noble`, `./gradlew check --no-daemon`) runs `generateJava` (DGS Codegen `8.9.0`), `generateProto` (`0.10.1`), compiles all modules under Java 25, and passes DGS (`DgsQueryExecutor` including `_entities` federation queries) + in-process gRPC tests across all 6 services. Build and smoke-test each non-root runtime image (`curl http://127.0.0.1:8080/actuator/health/readiness`).

3. **Compose the Cosmo Router supergraph and build the Bun + React + `urql` + `graphql-codegen` frontend.**
   - **Cosmo Router (`router/`):** write `router/graph.yaml` referencing `services/user/src/main/resources/schema/schema.graphqls` (`routing_url: http://127.0.0.1:9190/graphql`) and `services/order/src/main/resources/schema/schema.graphqls` (`routing_url: http://127.0.0.1:9195/graphql`), plus `router/config.yaml` (`listen_addr: "127.0.0.1:3002"`, `graphql_path: "/api/graphql"`, `headers.all.request` propagating `X-Canary`, `X-Demo-Id`, `X-Fail-First`). Run `wgc@0.136.2 router compose` via `./demo compose-graph` to generate `router/router.json` and `router/supergraph.graphql`. Package `docker/router.Dockerfile` from `ghcr.io/wundergraph/cosmo/router:0.382.0`.
   - **Frontend (`frontend/`):** scaffold with **Bun `1.4.5`**, **React `19.3.1`**, **Vite `8.4.1`**, **Tailwind `4.3.5`**, **`urql` `5.0.5`**, and **`@graphql-codegen/cli` `8.0.0` + `@graphql-codegen/client-preset` `7.0.1`** pointing at `../router/supergraph.graphql` (verify Codegen execution under Bun `1.4.5`; document/use Node 22.18+ container fallback if Codegen 8 hits a Bun runtime edge case).
   - Implement the four views using typed `urql` operations (`requestPolicy: 'network-only'`):
     1. **Federated Topology Map:** single federated query joining `user(id)` (`user-service`) + `quote` (`order-service` → 4 gRPC backends) with live status, latency, and `pricing` version badges.
     2. **HTTP/2 gRPC Canary Lab:** fires 50 `priceOnly` operations with a live `v1` vs `v2` bar chart + `X-Canary: true` toggle confirming 100% `v2`.
     3. **Zero-Trust L7 RBAC Lab:** runs allowed federated `quote` vs `deleteInventory` mutation (rendering Envoy L7 RBAC `PERMISSION_DENIED` from GraphQL error extensions).
     4. **Proxy Resilience Lab:** side-by-side triggers for `CONTROL` (`UNAVAILABLE`, attempt 1), `RETRY` (`OK`, attempt 2), and `SLOW` (`DEADLINE_EXCEEDED` at ~2s vs 5s backend).
   - Add `docker/frontend.Dockerfile` (`oven/bun:1.4.5` build → minimal static server on `:3000` serving `dist/` with SPA fallback and reverse-proxying `/api/graphql` to `http://127.0.0.1:3002/api/graphql`).
   - **Verify:** `./demo compose-graph` exits 0 and validates `router.json` + `supergraph.graphql`; in `frontend/`, `bun install --frozen-lockfile`, `bun run codegen`, `bun run typecheck`, `bun run test` (mocked `urql` exchanges), and `bun run build` all pass with zero Consul tokens or hardcoded hosts.

4. **Bring up the local Docker Compose mesh (18 containers) and verify baseline federated + gRPC flow.**
   - Configure `compose.yaml` (`10.77.0.0/24`): `consul` (`.10`, `127.0.0.1:8500`), `graphql-router` (`.15`, `cpus: "0.5"`, `mem_limit: 256m`) sharing its namespace with `frontend` (`127.0.0.1:3000:3000`) and `router-envoy`, plus 7 Spring Boot containers (`user` `.26`, `order` `.20`, `inventory` `.21`, `pricing-v1` `.22`, `pricing-v2` `.23`, `shipping` `.24`, `payment` `.25`, each with `cpus: "1.0"`, `mem_limit: 512m`) and their 7 paired Envoy `v1.40.2` sidecars.
   - `mesh-init` applies `service-defaults` (`http` on `graphql-router`, `user-service`, `order-service`; **`grpc`** on `inventory-service`, `pricing-service`, `shipping-service`, `payment-service`), wildcard `* -> * deny`, named intentions (`graphql-router → {user-service, order-service}`, `order-service → {pricing-service, shipping-service, payment-service}`, `shipping-service → inventory-service` `GetStock` only, `order-service → inventory-service` `GetStock` allow + final all-path deny), pricing `service-resolver` (`v1`/`v2`), `service-splitter` (80/20), and `service-router`.
   - **Verify:** `docker compose config -q`, `consul validate`, all 18 containers healthy, `docker inspect` confirms `NanoCpus = 1000000000` (1.0 CPU) on all 7 Spring Boot containers, all 8 parent/proxy pairs passing in Consul, a single federated `POST http://127.0.0.1:3000/api/graphql` query returns `user` + `quote` (including 2-hop `shipping → inventory` + `payment` auth), direct `:9090`/`:8080`/`:3002` and business paths on `:21500` fail from other namespaces, and `http://127.0.0.1:3000/` serves the React SPA.

5. **Prove identity, zero-trust GraphQL + gRPC L7 RBAC, and live authorization (`./demo security`).**
   - Inspect SPIFFE URI SANs (`spiffe://.../svc/<name>`) on loaded Envoy leaf certs via `/certs?format=json` (public metadata only).
   - From `consul`, run `openssl s_client` against `inventory` `:21000` using the public CA, `-verify_return_error`, service SNI, and **no client cert**; require valid server chain + inventory SPIFFE URI SAN and missing-client-cert TLS alert or inbound `ssl.fail_verify_no_cert` increment.
   - Prove direct `:9090`/`:8080` bypass is refused.
   - Prove L7 & lateral zero-trust enforcement:
     - Federated `user { quote }` = `OK` (`graphql-router → user`, `graphql-router → order → {inventory, pricing, shipping→inventory, payment}`).
     - `mutation { deleteInventory }` returns GraphQL error with `extensions.grpcStatus == "PERMISSION_DENIED"` and destination `inventory-envoy` RBAC denial increment (while local `DeleteStock` inside the `inventory` namespace succeeds).
     - `shipping → payment` and `pricing-v1 → inventory`/`payment` are denied by default-deny (`PERMISSION_DENIED` / RBAC counter increment).
   - Live intention toggle: replace `inventory-service`'s intention entry via `docker compose exec -T consul consul config write - < ...` to deny `order-service`, poll federated `quote` until `inventory` fails with `PERMISSION_DENIED` + destination Envoy RBAC evidence while `user-service` & `pricing-service` still succeed, restore via shell trap, and poll back to clean full response. Assert unchanged container IDs/start times. Expose `./demo reset`.
   - **Verify:** passes twice consecutively with clean restoration and unchanged container start times.

6. **Prove HTTP/2 gRPC canary splitting, metadata routing, and proxy resilience (`./demo traffic` & `./demo resilience`).**
   - **Traffic (`./demo traffic`):** inspect `/v1/discovery-chain/pricing-service`, assert active `order-envoy` route weights (80/20) and exact subset cluster IPs (`pricing-v1`, `pricing-v2`). Sample ≥200 unheaded `priceOnly` GraphQL queries through Cosmo Router over `order-service`'s **single persistent gRPC channel** to `pricing-service`—proving Envoy performs true **HTTP/2 per-RPC L7 load balancing** (report `v1`/`v2` counts, require clean responses + known version on all). Assert ≥10 `X-Canary: true` queries propagate through Cosmo Router → `order-service` → gRPC `x-canary: true` and all route to `v2`. Shift splitter live to 100% `v1`, verify loaded route + 50 consecutive unheaded queries returning `v1` while `X-Canary: true` still selects `v2`, then restore 80/20 via trap and re-verify loaded weights.
   - **Resilience (`./demo resilience`):** on pinned-`v1` gRPC routes with fresh `X-Demo-Id` header propagated through Cosmo Router:
     - `scenario: CONTROL` (`GetControlPrice`, no retry) returns GraphQL error with `extensions.grpcStatus == "UNAVAILABLE"` and `attempt == 1`.
     - `scenario: RETRY` (`GetRetryPrice`, `RetryOn = ["unavailable", "connect-failure"]`, `NumRetries = 1`, `RequestTimeout = "2s"`) returns `OK` with `attempt == 2` for **one** order call, asserting 1 order log line, 2 `pricing-v1` log lines, and `order-envoy` `upstream_rq_retry` delta = 1.
     - `scenario: SLOW` (`GetSlowPrice`, `RequestTimeout = "2s"`, no retry) returns GraphQL error with `extensions.grpcStatus == "DEADLINE_EXCEEDED"`, asserting `order-envoy` pricing-cluster `upstream_rq_timeout` increment and `time_total` ~2s (not ~5s) with `--max-time 10`.
   - **Verify:** inspect loaded Envoy gRPC retry/timeout route config; run both scripts twice without resetting containers.

7. **Author the AWS ECS Fargate + Consul + Cosmo + S3/CloudFront Terraform stack (`infra/ecs/`).**
   - **`versions.tf` & `variables.tf`:** `required_version = ">= 1.10, < 2.0"`, `hashicorp/aws ~> 6.0` (verified with `terraform init && terraform validate` against `hashicorp/consul-ecs/aws` `v0.11.0`; constrain to `~> 5.100` if any submodule hits a v6 schema change), `cpu_architecture` defaulting to `ARM64`.
   - **`vpc.tf`, `ecr.tf`, `ecs_cluster.tf`:** native AWS VPC resources (2 public subnets for ALB + single NAT Gateway, 2 private subnets for ECS tasks), 7 ECR repositories (`graphql-router`, `user`, `order`, `inventory`, `pricing`, `shipping`, `payment`), ECS cluster, short-retention CloudWatch log groups, and least-privilege security groups (CloudFront → ALB → API Gateway `:8443`, mesh sidecars `:20000`, Consul HTTPS/gRPC `:8501`/`:8503`).
   - **`consul_control_plane.tf`:** `dev-server` (`consul_image = "hashicorp/consul:2.1.1"`, `tls = true`, `acls = true`, private subnets, Secrets Manager CA + bootstrap token) and `controller` (`name_prefix`, `tls = true`, `consul_ca_cert_arn`, `consul_bootstrap_token_secret_arn`).
   - **`services.tf`:** eight `mesh-task` modules + `aws_ecs_service` (`FARGATE`, `desired_count = 1`, `enable_execute_command = true`, `runtime_platform.cpu_architecture = var.cpu_architecture`):
     - **`graphql-router`** (`cpu = 512`, `memory = 1024`, `port = 3002`, upstreams `user-service` `9190` and `order-service` `9195`, ECS `healthCheck` on `http://127.0.0.1:3002/health`).
     - **All 7 Spring Boot tasks** (`user`, `order`, `inventory`, `pricing-v1`, `pricing-v2`, `shipping`, `payment`) enforce **`cpu = 1024` (1 vCPU hard ceiling)**, **`memory = 2048`**, `enable_transparent_proxy = false`, `tls = true`, `acls = true`, `consul_dataplane_image = "hashicorp/consul-dataplane:2.1.1"`, container share weight `cpu = 768`, `JAVA_TOOL_OPTIONS="-XX:ActiveProcessorCount=1 -XX:MaxRAMPercentage=50.0"`, and native ECS `healthCheck` on `http://127.0.0.1:8080/actuator/health/readiness`.
     - `user` & `order` register `port = 8080` (`Protocol = "http"`); `inventory`, `pricing-v1`/`v2` (`consul_service_name = "pricing-service"`, `consul_service_meta = { version = "v1"|"v2" }`), `shipping`, and `payment` register **`port = 9090`** (`Protocol = "grpc"`). Attach SSM `ssmmessages:*` task role policy for ECS Exec.
   - **`api_gateway.tf` & `consul/ecs/*.hcl`:** AWS ALB (`:8443`, health `/health`) → `gateway-task` (`kind = "api-gateway"`, `tls = true`, `acls = true`, `consul_dataplane_image = "hashicorp/consul-dataplane:2.1.1"`), plus Consul `api-gateway`, `http-route` (`/api/graphql` → `graphql-router`), and gateway → `graphql-router` intention.
   - **`frontend.tf`:** private S3 bucket (Block Public Access ON, SSE-S3), CloudFront OAC + S3 bucket policy permitting only the CloudFront distribution ARN, CloudFront distribution with default behavior (`/*` → S3 REST origin + SPA `403`/`404` → `/index.html`) and `/api/*` behavior → ALB origin allowing `POST` with `CachingDisabled` + `AllViewerExceptHostHeader`.
   - **Verify (local/static):** `terraform fmt -check -recursive infra/ecs` and `terraform init -backend=false && terraform validate` pass cleanly; verify all 7 Java task definitions specify `cpu = "1024"`, `memory = "2048"`, `enable_transparent_proxy = false`, `tls = true`, `acls = true`, private S3 + OAC, and zero hardcoded credentials.

8. **Add AWS ECS/Frontend automation, finish the unified runbook, and rehearse verification.**
   - Add `./demo ecs push` (builds & pushes 6 Spring Boot images + `graphql-router` image to ECR), `./demo ecs push-frontend` (`bun run codegen && bun run build`, `aws s3 sync frontend/dist s3://<bucket> --delete`, CloudFront invalidation), `./demo ecs deploy` (`terraform apply` + `./demo ecs apply-config` via `scripts/ecs-consul.sh` using ECS Exec on `dev-server` + `./demo ecs push-frontend`), `./demo ecs verify` (runs all federated GraphQL security, HTTP/2 gRPC canary, and resilience checks through CloudFront HTTPS `/api/graphql` + ECS Exec in-task probes for SPIFFE certs, lateral denials, Envoy counters, and trap-based baseline restoration), and `./demo ecs destroy` (empties S3 bucket + `terraform destroy`).
   - Write `README.md` with both diagrams, local & AWS quick starts, 1-vCPU sizing explanation, Gradle/DGS/Cosmo/urql workflow, React UI walkthrough, actual demo transcripts, manual CLI/curl runbook, estimated AWS hourly cost & teardown checklist, and troubleshooting.
   - **Verify (local on box):** clean local teardown → `./demo doctor` → `./demo compose-graph` → `./demo up` → `./demo verify` → `./demo verify` → test-only injected failures after live deny and 100%-v1 weight shift (confirm nonzero exit + automatic trap restoration with unchanged start times) → smoke-check React SPA at `http://127.0.0.1:3000/` → `./demo down` → verify zero lingering containers/listeners and clean `git diff`.
   - **Verify (AWS ECS from operator admin shell):** run `./demo doctor --ecs`, `./demo ecs deploy`, open the CloudFront HTTPS URL in browser to verify the live `urql` visualizer, run `./demo ecs verify` twice, confirm `cpu = 1024` via `aws ecs describe-task-definition`, then `./demo ecs destroy` and verify zero lingering AWS resources.

## Risks and boundaries

- **Fargate CPU semantics:** container `cpu` is a share weight on Fargate, not a hard ceiling; setting task `cpu = 1024` enforces the 1-vCPU hard cap across each Spring Boot app + `consul-dataplane` + `consul-ecs-health-sync`. Monitor startup times on initial ECS deploy and tune `healthCheck.startPeriod` rather than silently raising task CPU past 1024.
- **Local container count & RAM:** running 7 Spring Boot JVMs + Cosmo Router + 8 Envoys + Consul + frontend locally uses ~2.8–3.5 GB RAM steady state (recommend ≥ 8 GB Docker RAM; this box has 15.7 GB).
- **DGS Codegen `8.9.0` & `graphql-codegen` `8.0.0` verification gates:** verify `./gradlew generateJava` under Gradle `9.9.3` + Java 25 in Step 2 and `bun run codegen` under Bun `1.4.5` in Step 3 (keeping a clean Node 22.18+ container fallback if Codegen 8 requires Node).
- **`wgc` version pinning:** always pin `wgc@0.136.2` explicitly (avoid `bunx wgc@latest` per Cosmo CLI guidance).
- **gRPC + HTTP/2 client channel behavior:** `order-service` must reuse a single `ManagedChannel` per upstream so the 80/20 canary test genuinely proves Envoy's HTTP/2 per-RPC L7 load balancing.
- **CloudFront `/api/*` origin forwarding:** CloudFront must allow `POST` and use `CachingDisabled` + `AllViewerExceptHostHeader` so GraphQL requests and `X-Canary`/`X-Demo-Id`/`X-Fail-First` headers reach Cosmo Router uncached.
- **Execution boundary on this coding box:** `aws` CLI and `terraform apply` stay off-box in the operator's admin shell. Local Compose steps + Gradle/DGS/frontend tests + Terraform static validation run locally; live AWS deploy/verify runs from the operator's AWS-authenticated shell.
- **AWS cost & cleanup:** CloudFront + S3 + ALB + NAT Gateway + ~11 Fargate tasks incur hourly AWS charges while running. Always finish demos with `./demo ecs destroy`.
- **Out of scope:** Kubernetes/Nomad, HCP Consul Dedicated, multi-node HA Consul server cluster, custom Route53 domain / ACM cert on the ALB (CloudFront provides HTTPS to the browser), non-Java backend implementations (documented as drop-in polyglot patterns in `README.md`), Prometheus/Grafana/Jaeger, databases, load benchmarks, and changes to repository visibility or GitHub settings.

## References

[Spring Boot 4.2.0 release](https://github.com/spring-projects/spring-boot/releases/tag/v4.2.0) · [Spring Boot 4.2 gRPC reference](https://docs.spring.io/spring-boot/4.2/reference/io/grpc.html) · [Netflix DGS 12.2.0](https://github.com/Netflix/dgs-framework/releases/tag/v12.2.0) · [DGS Codegen 8.9.0](https://github.com/Netflix/dgs-codegen/releases/tag/v8.9.0) · [Protobuf Gradle Plugin 0.10.1](https://github.com/google/protobuf-gradle-plugin/releases/tag/v0.10.1) · [Gradle 9.9.3 compatibility](https://docs.gradle.org/9.9.3/userguide/compatibility.html) · [WunderGraph Cosmo Router 0.382.0](https://github.com/wundergraph/cosmo/releases/tag/router%400.382.0) · [Cosmo local composition](https://cosmo-docs.wundergraph.com/cli/router/compose) · [urql 5.0.5](https://github.com/urql-graphql/urql/releases/tag/urql%405.0.5) · [GraphQL Codegen](https://the-guild.dev/graphql/codegen/plugins/presets/preset-client) · [Consul on ECS architecture](https://developer.hashicorp.com/consul/docs/reference/architecture/ecs) · [Terraform AWS Consul-ECS v0.11.0](https://registry.terraform.io/modules/hashicorp/consul-ecs/aws/0.11.0) · [CloudFront S3 OAC](https://docs.aws.amazon.com/AmazonCloudFront/latest/DeveloperGuide/private-content-restricting-access-to-s3.html)
