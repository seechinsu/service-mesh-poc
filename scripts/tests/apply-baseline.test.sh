#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd -- "$(dirname -- "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd -- "$SCRIPT_DIR/../.." && pwd)"
APPLY_SCRIPT="$REPO_ROOT/scripts/apply-baseline.sh"

TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

FAKE_BIN="$TMP_DIR/bin"
mkdir -p "$FAKE_BIN"

cat <<'STUB' > "$FAKE_BIN/consul"
#!/bin/sh
set -eu
printf '%s|%s|%s\n' "${CONSUL_HTTP_ADDR:-}" "${CONSUL_CACERT:-}" "$*" >> "$FAKE_CONSUL_LOG"
if [ -n "${FAKE_CONSUL_FAIL_ON:-}" ]; then
  case "$*" in
    *"$FAKE_CONSUL_FAIL_ON"*)
      printf 'simulated consul write failure on %s\n' "$*" >&2
      exit 42
      ;;
  esac
fi
STUB
chmod +x "$FAKE_BIN/consul"

# Pin the applier to this test's private stub so an inherited CONSUL_BIN can
# never reach a real Consul, and drop stub/path-specific variables that could
# leak in from the caller's environment.
export CONSUL_BIN="$FAKE_BIN/consul"
unset FAKE_CONSUL_LOG FAKE_CONSUL_FAIL_ON ENTRIES_DIR
unset CONSUL_HTTP_ADDR CONSUL_CACERT CONSUL_HTTP_TOKEN

PASS_COUNT=0

fail() {
  printf '[FAIL] %s\n' "$1" >&2
  exit 1
}

pass() {
  PASS_COUNT=$((PASS_COUNT + 1))
  printf '[PASS] %s\n' "$1"
}

assert_eq() {
  local actual="$1"
  local expected="$2"
  local msg="$3"
  if [[ "$actual" != "$expected" ]]; then
    fail "$msg (expected: '$expected', actual: '$actual')"
  fi
}

# --- Test 1: Baseline write order and exact scope ---
LOG1="$TMP_DIR/log1.txt"
: > "$LOG1"
PATH="$FAKE_BIN:$PATH" FAKE_CONSUL_LOG="$LOG1" \
  sh "$APPLY_SCRIPT" >/dev/null

expected_entries=(
  "00-defaults-graphql-router.hcl"
  "00-defaults-inventory-service.hcl"
  "00-defaults-order-service.hcl"
  "00-defaults-payment-service.hcl"
  "00-defaults-pricing-service.hcl"
  "00-defaults-shipping-service.hcl"
  "00-defaults-user-service.hcl"
  "10-intentions-default-deny.hcl"
  "10-intentions-inventory-service.hcl"
  "10-intentions-order-service.hcl"
  "10-intentions-payment-service.hcl"
  "10-intentions-pricing-service.hcl"
  "10-intentions-shipping-service.hcl"
  "10-intentions-user-service.hcl"
  "20-resolver-pricing-service.hcl"
  "30-splitter-pricing-service.hcl"
  "40-router-pricing-service.hcl"
)

mapfile -t actual_lines < "$LOG1"
assert_eq "${#actual_lines[@]}" "${#expected_entries[@]}" "baseline write count"

for i in "${!expected_entries[@]}"; do
  expected_cmd="config write $REPO_ROOT/consul/entries/${expected_entries[$i]}"
  actual_cmd="${actual_lines[$i]#*\|*\|}"
  assert_eq "$actual_cmd" "$expected_cmd" "write #$((i + 1)) order and target"
done

if grep -q 'scenarios/' "$LOG1"; then
  fail "baseline must never write files from consul/scenarios/"
fi
if grep -q '10-intentions-graphql-router' "$LOG1"; then
  fail "baseline must not include environment-specific graphql-router ingress intention"
fi
pass "baseline writes all 17 entries in deterministic dependency order without scenarios"

# --- Test 2: Custom ENTRIES_DIR arg, CLI env passthrough, and stray scenario ignored ---
CUSTOM_DIR="$TMP_DIR/custom-entries"
cp -R "$REPO_ROOT/consul/entries" "$CUSTOM_DIR"
cp "$REPO_ROOT/consul/scenarios/intentions-inventory-deny-order.hcl" "$CUSTOM_DIR/"
cp "$REPO_ROOT/consul/scenarios/splitter-pricing-v1-only.hcl" "$CUSTOM_DIR/"

LOG2="$TMP_DIR/log2.txt"
: > "$LOG2"
PATH="$FAKE_BIN:$PATH" \
  FAKE_CONSUL_LOG="$LOG2" \
  CONSUL_HTTP_ADDR="http://10.77.0.10:8500" \
  CONSUL_CACERT="/etc/consul/ca.pem" \
  sh "$APPLY_SCRIPT" "$CUSTOM_DIR" >/dev/null

mapfile -t custom_lines < "$LOG2"
assert_eq "${#custom_lines[@]}" "17" "custom dir write count (ignoring unprefixed scenario files)"
for i in "${!expected_entries[@]}"; do
  expected_custom_cmd="config write $CUSTOM_DIR/${expected_entries[$i]}"
  actual_custom_cmd="${custom_lines[$i]#*\|*\|}"
  assert_eq "$actual_custom_cmd" "$expected_custom_cmd" "custom dir write #$((i + 1)) targets ENTRIES_DIR"
done
first_meta="${custom_lines[0]%\|*}"
assert_eq "$first_meta" "http://10.77.0.10:8500|/etc/consul/ca.pem" "Consul CLI env passthrough"
if grep -qE 'intentions-inventory-deny-order|splitter-pricing-v1-only' "$LOG2"; then
  fail "unprefixed scenario files must never be applied by apply-baseline.sh"
fi
pass "custom ENTRIES_DIR argument and Consul CLI env passthrough work; scenario files ignored"

# --- Test 2b: ENTRIES_DIR environment variable invocation ---
LOG2B="$TMP_DIR/log2b.txt"
: > "$LOG2B"
PATH="$FAKE_BIN:$PATH" \
  FAKE_CONSUL_LOG="$LOG2B" \
  ENTRIES_DIR="$CUSTOM_DIR" \
  sh "$APPLY_SCRIPT" >/dev/null
mapfile -t env_dir_lines < "$LOG2B"
assert_eq "${#env_dir_lines[@]}" "17" "ENTRIES_DIR env var write count"
for i in "${!expected_entries[@]}"; do
  expected_env_dir_cmd="config write $CUSTOM_DIR/${expected_entries[$i]}"
  actual_env_dir_cmd="${env_dir_lines[$i]#*\|*\|}"
  assert_eq "$actual_env_dir_cmd" "$expected_env_dir_cmd" "ENTRIES_DIR env write #$((i + 1)) targets custom paths"
done
pass "ENTRIES_DIR environment variable invocation writes all 17 baseline entries from the custom directory"

# --- Test 3: Abort immediately on first write failure ---
LOG3="$TMP_DIR/log3.txt"
: > "$LOG3"
set +e
PATH="$FAKE_BIN:$PATH" \
  FAKE_CONSUL_LOG="$LOG3" \
  FAKE_CONSUL_FAIL_ON="10-intentions-default-deny.hcl" \
  sh "$APPLY_SCRIPT" >/dev/null 2>&1
rc=$?
set -e

assert_eq "$rc" "42" "exit code propagated on write failure"
mapfile -t fail_lines < "$LOG3"
assert_eq "${#fail_lines[@]}" "8" "aborts immediately after failing on 8th entry"
last_cmd="${fail_lines[7]#*\|*\|}"
assert_eq "$last_cmd" "config write $REPO_ROOT/consul/entries/10-intentions-default-deny.hcl" "last attempted write is the failing entry"
pass "aborts on first write failure and propagates nonzero exit status"

# --- Test 4: Rejects missing directory and scenario-only directory ---
LOG4="$TMP_DIR/log4.txt"
: > "$LOG4"
if PATH="$FAKE_BIN:$PATH" FAKE_CONSUL_LOG="$LOG4" sh "$APPLY_SCRIPT" "$TMP_DIR/does-not-exist" >/dev/null 2>&1; then
  fail "expected nonzero exit for missing entries directory"
fi
if PATH="$FAKE_BIN:$PATH" FAKE_CONSUL_LOG="$LOG4" sh "$APPLY_SCRIPT" "$REPO_ROOT/consul/scenarios" >/dev/null 2>&1; then
  fail "expected nonzero exit when pointed at consul/scenarios"
fi
assert_eq "$(wc -l < "$LOG4" | tr -d ' ')" "0" "zero consul invocations on invalid entries directory"
pass "rejects missing and scenario-only directories with zero writes"

# --- Test 5: Preflight rejects otherwise complete dirs missing one entry ---
for missing_entry in "10-intentions-default-deny.hcl" "40-router-pricing-service.hcl"; do
  partial_dir="$TMP_DIR/partial-${missing_entry%.hcl}"
  cp -R "$REPO_ROOT/consul/entries" "$partial_dir"
  rm "$partial_dir/$missing_entry"

  partial_log="$TMP_DIR/log-${missing_entry%.hcl}.txt"
  : > "$partial_log"
  set +e
  partial_stderr="$(PATH="$FAKE_BIN:$PATH" FAKE_CONSUL_LOG="$partial_log" \
    sh "$APPLY_SCRIPT" "$partial_dir" 2>&1 >/dev/null)"
  rc=$?
  set -e

  if [ "$rc" -eq 0 ]; then
    fail "expected nonzero exit for partial entries dir missing $missing_entry"
  fi
  assert_eq "$(wc -l < "$partial_log" | tr -d ' ')" "0" \
    "zero consul invocations when $missing_entry is missing"
  case "$partial_stderr" in
    *"$partial_dir/$missing_entry"*) ;;
    *) fail "error output must name missing file $partial_dir/$missing_entry (got: $partial_stderr)" ;;
  esac
done
pass "validates otherwise complete dirs missing an early or late entry before any write"

printf 'All %d tests passed.\n' "$PASS_COUNT"
