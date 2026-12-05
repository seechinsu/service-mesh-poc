# PROJECT KNOWLEDGE BASE — service-mesh-poc

## OVERVIEW
HashiCorp Consul + Envoy service mesh POC with **Java 25 LTS**, **Spring Boot 4.2.0**, **Gradle 9.9.3** (Kotlin DSL), **Netflix DGS 12.2.0** (+ DGS Codegen `8.9.0`) Apollo Federation v2 subgraphs composed by **WunderGraph Cosmo Router `0.382.0`**, **east–west gRPC** (`com.google.protobuf` `0.10.1`), a **React 19 + Bun 1.4.5 + `urql` + `graphql-codegen`** frontend deployed to **S3 + CloudFront**, **Docker Compose** for local verification, and **AWS ECS Fargate** via Terraform (`hashicorp/consul-ecs/aws` `v0.11.0`).

Full architecture and 8-step plan: [`.opencode/plans/service-mesh-poc.md`](./.opencode/plans/service-mesh-poc.md).

## LOCKED VERSIONS (DO NOT DRIFT WITHOUT COMPATIBILITY CHECK)
- **Java:** 25 LTS (`eclipse-temurin:25-jre-noble`; `docker/app.Dockerfile` must install `curl` + `ca-certificates` because `25-jre-noble` omits `curl`)
- **Gradle:** `9.9.3` (`gradle:9.9.3-jdk25-noble`, Kotlin DSL, `gradle/libs.versions.toml`)
- **Spring Boot:** `4.2.0` (first-party `spring-boot-starter-grpc-server` / `-client`, Boot-managed Protobuf `4.36.2` & gRPC `1.84.1`)
- **Netflix DGS:** `12.2.0` (`graphql-dgs-platform-dependencies:12.2.0`, `dgs-starter`, `dgs-starter-test`) + **DGS Codegen `8.9.0`** (`com.netflix.dgs.codegen`)
- **Protobuf Gradle Plugin:** `0.10.1` (`com.google.protobuf`)
- **Cosmo Router:** `ghcr.io/wundergraph/cosmo/router:0.382.0` (Apache 2.0, Go) + **`wgc@0.136.2`** (`router compose` offline, no SaaS account)
- **Frontend:** `oven/bun:1.4.5`, React `19.3.1`, Vite `8.4.1`, Tailwind `4.3.5`, `urql` `5.0.5`, `@graphql-codegen/cli` `8.0.0`, `@graphql-codegen/client-preset` `7.0.1`
- **Mesh:** `hashicorp/consul:2.1.1`, `hashicorp/consul-dataplane:2.1.1` (bundles Envoy `1.40.2`), `envoyproxy/envoy:v1.40.2` (exact Compose/ECS parity)
- **AWS ECS Terraform:** Terraform `>= 1.10, < 2.0` (`1.17.3`), `hashicorp/consul-ecs/aws` `v0.11.0`, `hashicorp/aws` `~> 6.0` (fall back to `~> 5.100` if any submodule hits a v6 schema error on `terraform validate`)

## NON-NEGOTIABLE CONVENTIONS & CONSTRAINTS
1. **Zero mesh libraries in Java or Cosmo:** never add `spring-cloud-starter-consul-discovery`, client-side load balancers, Resilience4j retries, or app-managed TLS keystores. All discovery, mTLS, L7 intentions, 80/20 splitting, retries, and timeouts belong in Consul + Envoy.
2. **Strict loopback binding:** all business listeners bind to `127.0.0.1` (`:8080` for DGS subgraphs & Actuator health; `:9090` for gRPC servers; `:3002` for Cosmo Router). Never fix connectivity failures by binding Java apps to `0.0.0.0`.
3. **1 vCPU cap on every Spring Boot app:**
   - Local Compose: `cpus: "1.0"`, `mem_limit: 512m`, `JAVA_TOOL_OPTIONS="-XX:ActiveProcessorCount=1 -XX:MaxRAMPercentage=50.0"`.
   - AWS ECS Fargate: task `cpu = 1024` (hard 1-vCPU Fargate task ceiling), `memory = 2048`, app container `cpu = 768`, same `JAVA_TOOL_OPTIONS`, and `enable_transparent_proxy = false` (required on Fargate).
4. **Control-plane security boundary:** the React frontend only calls `/api/graphql` (`POST`) and never holds Consul ACL tokens or mutates Consul config entries. Never commit secrets, `.tfvars`, or private keys.
5. **Branches & PRs:** agents push only `agent/*` branches and open PRs against `main`. Never push directly to `main`.

## COMMANDS
```bash
./demo doctor           # Check local Docker/Compose/Bun/CLI prerequisites
./demo doctor --ecs     # Check AWS ECS / Terraform / SSM operator prerequisites
```

## CI
`.github/workflows/ci.yml` runs on all PRs and `main` pushes:
- `repo-checks`: Bash syntax (`bash -n`), ShellCheck, ignore files, and `./demo doctor`
- `java-gradle`: runs `./gradlew check --no-daemon` on Java 25 once `gradlew` exists
- `frontend-bun`: runs `bun install --frozen-lockfile`, `typecheck`, `test`, `build` once `frontend/package.json` exists
- `consul-and-compose`: runs `docker compose config -q` and `consul validate` once Compose/Consul configs exist
- `terraform-ecs`: runs `terraform fmt -check`, `init -backend=false`, `validate` once `infra/ecs/*.tf` exist
