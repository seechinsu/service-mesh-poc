#!/usr/bin/env bash
set -euo pipefail

root="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/../.." && pwd)"
test -f "$root/services/order/build.gradle.kts"
test -f "$root/services/order/src/main/resources/schema/schema.graphqls"

wait_script="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")/.." && pwd)/wait.sh"
tmp_dir="$(mktemp -d)"
trap 'rm -rf "$tmp_dir"' EXIT

# Stub HTTP only; exercise the real jq predicates, polling and exit statuses.
cat > "$tmp_dir/curl" <<'STUB'
#!/usr/bin/env bash
set -euo pipefail
url="${!#}"
printf '%s\n' "$url" >> "$WAIT_TEST_LOG"
case "$url" in
  http://127.0.0.1:8500/v1/status/leader)
    if [[ "$WAIT_TEST_MODE" == no_leader ]] ||
      [[ "$WAIT_TEST_MODE" == recovering && $(grep -cxF "$url" "$WAIT_TEST_LOG") == 1 ]]; then
      echo '""'
    else
      echo '"10.77.0.10:8300"'
    fi
    ;;
  http://127.0.0.1:8500/v1/connect/ca/roots)
    if [[ "$WAIT_TEST_MODE" == no_roots ]]; then echo '{"Roots":[]}'; else echo '{"Roots":[{"ID":"root"}]}'; fi
    ;;
  http://127.0.0.1:8500/v1/health/service/pricing-service\?passing=true)
    version=v2
    if [[ "$WAIT_TEST_MODE" == wrong_pricing_version ]]; then version=v1; fi
    printf '[{"Service":{"ID":"pricing-v2","Meta":{"version":"%s"}}},{"Service":{"ID":"pricing-v1","Meta":{"version":"v1"}}}]\n' "$version"
    ;;
  http://127.0.0.1:8500/v1/health/service/pricing-service-sidecar-proxy\?passing=true)
    if [[ "$WAIT_TEST_MODE" == missing_proxy ]]; then
      echo '[{"Service":{"ID":"pricing-v1-sidecar-proxy"}}]'
    else
      echo '[{"Service":{"ID":"pricing-v1-sidecar-proxy"}},{"Service":{"ID":"pricing-v2-sidecar-proxy"}}]'
    fi
    ;;
  http://127.0.0.1:8500/v1/health/service/*\?passing=true)
    name="${url##*/}"
    printf '[{"Service":{"ID":"%s"}}]\n' "${name%\?passing=true}"
    ;;
  http://127.0.0.1:3000/api/graphql)
    [[ " $* " == *' --request POST '* && "$*" == *'user(id: \"u-1\")'* && "$*" == *'payment { status }'* ]]
    data='"data":{"user":{"quote":{"payment":{"status":"AUTHORIZED"}}}}'
    case "$WAIT_TEST_MODE" in
      http_201) printf '{%s}\n201' "$data" ;;
      graphql_errors) printf '{%s,"errors":[{"message":"backend failed"}]}\n200' "$data" ;;
      null_payment) printf '{"data":{"user":{"quote":{"payment":null}}}}\n200' ;;
      recovering) printf '{%s}\n200' "$data" ;;
      *) printf '{%s,"errors":[]}\n200' "$data" ;;
    esac
    ;;
  *) exit 2 ;;
esac
STUB
chmod +x "$tmp_dir/curl"
export PATH="$tmp_dir:$PATH"
export WAIT_TEST_LOG="$tmp_dir/requests.log"

fail() {
  printf '[FAIL] %s\n' "$1" >&2
  cat "$tmp_dir/output" >&2
  exit 1
}

run_wait() {
  : > "$WAIT_TEST_LOG"
  WAIT_TEST_MODE="$1" WAIT_TIMEOUT_SECS="$2" "$wait_script" > "$tmp_dir/output" 2>&1
}

run_wait ready 5 || fail 'a healthy mesh should pass'
grep -qF 'Ready: federated GraphQL smoke query' "$tmp_dir/output" || fail 'missing success message'
for name in graphql-router user-service order-service inventory-service pricing-service shipping-service payment-service; do
  for suffix in '' -sidecar-proxy; do
    grep -qxF "http://127.0.0.1:8500/v1/health/service/$name$suffix?passing=true" "$WAIT_TEST_LOG" ||
      fail "did not check $name$suffix"
  done
done
printf '[PASS] healthy mesh checks all passing registrations and runs the federated query\n'

run_wait recovering 5 || fail 'should retry after an empty leader response and accept a response without errors'
[[ $(grep -cxF 'http://127.0.0.1:8500/v1/status/leader' "$WAIT_TEST_LOG") == 2 ]] || fail 'leader was not retried'
printf '[PASS] retries until Consul elects a leader and accepts GraphQL without an errors field\n'

expect_timeout() {
  local mode="$1" diagnostic="$2" reaches_graphql="$3"
  if run_wait "$mode" 2; then fail "$mode should not pass"; fi
  grep -qF 'Timed out after 2s' "$tmp_dir/output" || fail "missing timeout for $mode"
  grep -qF "$diagnostic" "$tmp_dir/output" || fail "missing diagnostic for $mode"
  if grep -qxF 'http://127.0.0.1:3000/api/graphql' "$WAIT_TEST_LOG"; then
    [[ "$reaches_graphql" == yes ]] || fail "GraphQL ran before Consul and mesh were ready ($mode)"
  else
    [[ "$reaches_graphql" == no ]] || fail "GraphQL did not run ($mode)"
  fi
  printf '[PASS] %s times out with a diagnostic\n' "$mode"
}

expect_timeout no_leader 'No elected leader' no
expect_timeout no_roots 'No Connect CA roots' no
expect_timeout wrong_pricing_version 'pricing-service (v1 and v2)' no
expect_timeout missing_proxy 'pricing-service-sidecar-proxy (v1 and v2)' no
expect_timeout http_201 'HTTP 201 (expected 200)' yes
expect_timeout graphql_errors 'error-free JSON with payment.status=AUTHORIZED' yes
expect_timeout null_payment 'error-free JSON with payment.status=AUTHORIZED' yes
