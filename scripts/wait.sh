#!/usr/bin/env bash
# Wait for the local Compose mesh and its end-to-end federated quote query.
set -euo pipefail

readonly consul_url='http://127.0.0.1:8500'
readonly graphql_url='http://127.0.0.1:3000/api/graphql'
readonly graphql_query='{"query":"{ user(id: \"u-1\") { id name tier quote { sku stock { stock } price { version } shipping { carrier } payment { status } totalCents } } }"}'
readonly timeout_secs="${WAIT_TIMEOUT_SECS:-120}"

if [[ ! "$timeout_secs" =~ ^[1-9][0-9]{0,8}$ ]]; then
  echo 'WAIT_TIMEOUT_SECS must be a positive integer (up to nine digits).' >&2
  exit 2
fi
for tool in curl jq; do
  if ! command -v "$tool" >/dev/null 2>&1; then
    printf 'Missing %s; install it or run ./demo doctor to check prerequisites.\n' "$tool" >&2
    exit 1
  fi
done

# Share one deadline across phases and cap each HTTP request by the time left.
readonly deadline=$((SECONDS + timeout_secs))
request() {
  local remaining=$((deadline - SECONDS))
  (( remaining > 0 )) || return 1
  if (( remaining > 5 )); then remaining=5; fi
  curl --disable --noproxy '*' -sS --max-time "$remaining" "$@"
}

check_consul() {
  pending="No elected leader at $consul_url/v1/status/leader."
  request -f "$consul_url/v1/status/leader" 2>/dev/null |
    jq -e 'type == "string" and length > 0' >/dev/null 2>&1 || return 1

  pending="No Connect CA roots at $consul_url/v1/connect/ca/roots."
  request -f "$consul_url/v1/connect/ca/roots" 2>/dev/null |
    jq -e '.Roots | type == "array" and length > 0' >/dev/null 2>&1
}

check_health() {
  local name="$1" body
  shift
  body=$(request -f "$consul_url/v1/health/service/$name?passing=true" 2>/dev/null) || return 1
  # Match IDs as well as counts; check pricing metadata for the parent instances.
  jq -e --arg name "$name" '
    type == "array" and
    (map(.Service.ID) | sort == ($ARGS.positional | sort)) and
    (if $name == "pricing-service" then
      all(.[]; .Service.ID == ("pricing-" + .Service.Meta.version))
    else true end)
  ' --args "$@" <<< "$body" >/dev/null 2>&1
}

check_mesh() {
  local name
  pending=
  for name in graphql-router user-service order-service inventory-service shipping-service payment-service; do
    check_health "$name" "$name" || pending+=" $name"
    check_health "$name-sidecar-proxy" "$name-sidecar-proxy" || pending+=" $name-sidecar-proxy"
  done

  # Consul derives proxy names from the parent name, but proxy IDs from parent IDs.
  check_health pricing-service pricing-v1 pricing-v2 || pending+=' pricing-service (v1 and v2)'
  check_health pricing-service-sidecar-proxy pricing-v1-sidecar-proxy pricing-v2-sidecar-proxy ||
    pending+=' pricing-service-sidecar-proxy (v1 and v2)'

  [[ -z "$pending" ]] && return 0
  pending="Expected passing registrations not confirmed:$pending"
  return 1
}

check_graphql() {
  local response status
  pending="Could not reach POST $graphql_url. Confirm port 3000 reaches the frontend listener."
  response=$(request --request POST --header 'Content-Type: application/json' --data "$graphql_query" \
    --write-out $'\n%{http_code}' "$graphql_url" 2>/dev/null) || return 1
  status="${response##*$'\n'}"
  pending="POST $graphql_url returned HTTP $status (expected 200)."
  [[ "$status" == 200 ]] || return 1

  pending="POST $graphql_url did not return error-free JSON with payment.status=AUTHORIZED."
  jq -es '
    length == 1 and (.[0] |
      ((has("errors") | not) or .errors == []) and
      .data.user.quote.payment.status == "AUTHORIZED")
  ' <<< "${response%$'\n'*}" >/dev/null 2>&1
}

wait_for() {
  local label="$1" probe="$2" hint="$3"
  pending=
  printf 'Waiting for %s...\n' "$label"
  while (( SECONDS < deadline )); do
    if "$probe"; then
      if (( SECONDS < deadline )); then
        printf 'Ready: %s\n' "$label"
        return 0
      fi
      pending=
    fi
    if (( SECONDS < deadline )); then sleep 1; fi
  done

  printf 'Timed out after %ss waiting for %s.\n  %s\n  %s\n' \
    "$timeout_secs" "$label" "${pending:-The deadline expired before the check could finish.}" "$hint" >&2
  exit 1
}

wait_for 'Consul leader and Connect CA roots' check_consul \
  'Check docker compose ps consul and docker compose logs consul.'
wait_for 'all eight Consul service/sidecar pairs' check_mesh \
  'Check docker compose ps -a and docker compose logs mesh-init <service> <service>-envoy.'
wait_for 'federated GraphQL smoke query' check_graphql \
  'Check docker compose logs frontend graphql-router graphql-router-envoy order order-envoy.'
