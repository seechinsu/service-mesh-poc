#!/usr/bin/env bash
set -euo pipefail

MODE="local"
if [[ "${1:-}" == "--ecs" ]]; then
  MODE="ecs"
elif [[ -n "${1:-}" ]]; then
  echo "Usage: ./demo doctor [--ecs]" >&2
  exit 2
fi

FAILURES=0
WARNINGS=0

pass() {
  printf "  [PASS] %-24s %s\n" "$1" "$2"
}

warn() {
  printf "  [WARN] %-24s %s\n" "$1" "$2"
  WARNINGS=$((WARNINGS + 1))
}

fail() {
  printf "  [FAIL] %-24s %s\n" "$1" "$2"
  if [[ -n "${3:-}" ]]; then
    printf "         -> %s\n" "$3"
  fi
  FAILURES=$((FAILURES + 1))
}

check_cmd() {
  local name="$1"
  local hint="$2"
  if command -v "$name" >/dev/null 2>&1; then
    local ver=""
    case "$name" in
      bash) ver="$(bash --version | head -n1)" ;;
      curl) ver="$(curl --version | head -n1)" ;;
      jq) ver="$(jq --version)" ;;
      bun) ver="bun $(bun --version)" ;;
      docker) ver="$(docker --version)" ;;
      terraform) ver="$(terraform version -json 2>/dev/null | jq -r '.terraform_version // empty' || terraform version | head -n1)" ;;
      aws) ver="$(aws --version 2>&1 | head -n1)" ;;
      session-manager-plugin) ver="$(session-manager-plugin --version 2>&1 | head -n1)" ;;
      *) ver="found at $(command -v "$name")" ;;
    esac
    pass "$name" "$ver"
  else
    fail "$name" "not found in PATH" "$hint"
  fi
}

echo "Service Mesh POC Preflight (${MODE} mode)"
echo "========================================"

check_cmd "bash" "Install Bash 4+ via your OS package manager."
if [[ "${BASH_VERSINFO[0]:-0}" -lt 4 ]]; then
  fail "bash version" "found ${BASH_VERSION:-unknown}; Bash 4+ required" "Install modern Bash (e.g., brew install bash on macOS)."
fi

check_cmd "curl" "Install curl via your OS package manager."
check_cmd "jq" "Install jq via your OS package manager (https://jqlang.org/download/)."
check_cmd "bun" "Install Bun 1.4.5+ (https://bun.sh/docs/installation) for frontend builds and tests."
check_cmd "docker" "Install Docker Engine / Docker Desktop (https://docs.docker.com/engine/install/)."

if command -v docker >/dev/null 2>&1; then
  if docker info >/dev/null 2>&1; then
    pass "docker daemon" "reachable (arch: $(uname -m))"
  else
    fail "docker daemon" "not reachable by current user" "Start Docker daemon and ensure your user can access the Docker socket."
  fi

  if docker buildx version >/dev/null 2>&1; then
    pass "docker buildx" "$(docker buildx version | head -n1)"
  else
    warn "docker buildx" "plugin not installed (classic builder fallback; install docker-buildx-plugin for multi-arch ECR builds)"
  fi
fi

if [[ "$MODE" == "local" ]]; then
  if command -v docker >/dev/null 2>&1 && docker compose version >/dev/null 2>&1; then
    pass "docker compose" "$(docker compose version)"
  else
    fail "docker compose" "Docker Compose CLI plugin not found" \
      "Install Docker Compose v5.8.1 (or v2.40.3+): https://docs.docker.com/compose/install/linux/"
  fi

  if command -v getconf >/dev/null 2>&1; then
    PAGESIZE="$(getconf PAGESIZE 2>/dev/null || true)"
    if [[ "$PAGESIZE" == "4096" ]]; then
      pass "kernel page size" "4096 bytes (Envoy ARM64/AMD64 compatible)"
    elif [[ -n "$PAGESIZE" ]]; then
      warn "kernel page size" "${PAGESIZE} bytes (Envoy ARM64 builds expect 4096-byte pages)"
    fi
  fi

  if command -v docker >/dev/null 2>&1 && docker info >/dev/null 2>&1; then
    CONFLICT_NET=""
    while IFS= read -r net_id; do
      [[ -z "$net_id" ]] && continue
      net_name="$(docker network inspect "$net_id" --format '{{.Name}}' 2>/dev/null || true)"
      subnets="$(docker network inspect "$net_id" --format '{{range .IPAM.Config}}{{.Subnet}} {{end}}' 2>/dev/null || true)"
      if [[ "$subnets" == *"10.77.0."* && "$net_name" != *"service-mesh-poc"* ]]; then
        CONFLICT_NET="${net_name} (${subnets})"
        break
      fi
    done < <(docker network ls -q 2>/dev/null || true)

    if [[ -n "$CONFLICT_NET" ]]; then
      warn "subnet 10.77.0.0/24" "already in use by Docker network ${CONFLICT_NET}; update compose.yaml + consul/agent/*.hcl consistently if needed"
    else
      pass "subnet 10.77.0.0/24" "no conflicting Docker bridge network detected"
    fi
  fi

  for port in 8500 3000; do
    if command -v ss >/dev/null 2>&1; then
      if ss -ltn "( sport = :${port} )" 2>/dev/null | tail -n +2 | grep -q .; then
        warn "host port :${port}" "already listening on host (ensure it is not another service before ./demo up)"
      else
        pass "host port :${port}" "available"
      fi
    fi
  done
else
  check_cmd "terraform" "Install Terraform >= 1.10 (recommended 1.17.3): https://developer.hashicorp.com/terraform/install"
  if command -v terraform >/dev/null 2>&1; then
    TF_VER="$(terraform version -json 2>/dev/null | jq -r '.terraform_version // empty' || true)"
    if [[ -n "$TF_VER" ]]; then
      TF_MAJOR="${TF_VER%%.*}"
      TF_REST="${TF_VER#*.}"
      TF_MINOR="${TF_REST%%.*}"
      if [[ "$TF_MAJOR" -lt 1 ]] || [[ "$TF_MAJOR" -eq 1 && "$TF_MINOR" -lt 10 ]]; then
        fail "terraform version" "found ${TF_VER}; >= 1.10 required" "Upgrade Terraform to 1.17.3+."
      fi
    fi
  fi
  check_cmd "aws" "Install AWS CLI v2: https://docs.aws.amazon.com/cli/latest/userguide/getting-started-install.html"
  check_cmd "session-manager-plugin" "Install AWS SSM Session Manager plugin for ECS Exec: https://docs.aws.amazon.com/systems-manager/latest/userguide/session-manager-working-with-install-plugin.html"
fi

echo "----------------------------------------"
echo "Summary: ${FAILURES} failure(s), ${WARNINGS} warning(s)."

if [[ "$FAILURES" -gt 0 ]]; then
  exit 1
fi
