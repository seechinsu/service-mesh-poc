#!/bin/sh
# Apply shared Consul CE 2.1.1 baseline config entries in dependency order:
#   service-defaults -> service-intentions -> service-resolver -> service-splitter -> service-router
#
# Intended to run as POSIX sh both on a host and inside hashicorp/consul:2.1.1
# (for example: sh /scripts/apply-baseline.sh /consul/entries).
# Honors standard Consul CLI environment variables (CONSUL_HTTP_ADDR,
# CONSUL_HTTP_TOKEN, CONSUL_CACERT, etc.) without assuming Docker, a host
# address, or credentials. Never applies files from consul/scenarios/.
#
# The exact required baseline filenames are listed in one ordered manifest
# below. Every entry is validated as a readable regular file before the first
# write, so a partial directory can never be partially applied, and files not
# listed in the manifest are never written.

set -eu

usage() {
  cat <<'USAGE'
Usage: apply-baseline.sh [ENTRIES_DIR]

Apply shared baseline Consul config entries in dependency order:
  1. service-defaults   (00-defaults-*.hcl)
  2. service-intentions (10-intentions-*.hcl)
  3. service-resolver   (20-resolver-*.hcl)
  4. service-splitter   (30-splitter-*.hcl)
  5. service-router     (40-router-*.hcl)

The 17 required baseline files are validated up front and only then applied
in dependency order. Unlisted files, including replacements in
consul/scenarios/, are never applied.

Arguments:
  ENTRIES_DIR   Directory containing baseline *.hcl entries.
                Defaults to $ENTRIES_DIR if set, otherwise <repo>/consul/entries.

Environment:
  CONSUL_BIN    Consul CLI executable name or path (default: consul).
  CONSUL_*      Passed through untouched to `consul config write`.

Examples:
  sh scripts/apply-baseline.sh
  sh scripts/apply-baseline.sh /consul/entries
  ENTRIES_DIR=/consul/entries sh scripts/apply-baseline.sh
USAGE
}

if [ "$#" -gt 1 ]; then
  usage >&2
  exit 2
fi

if [ "${1:-}" = "-h" ] || [ "${1:-}" = "--help" ]; then
  usage
  exit 0
fi

if [ "$#" -eq 1 ]; then
  ENTRIES_DIR="$1"
elif [ -z "${ENTRIES_DIR:-}" ]; then
  case "$0" in
    */*) SCRIPT_DIR_RAW="${0%/*}" ;;
    *)   SCRIPT_DIR_RAW="." ;;
  esac
  [ -n "$SCRIPT_DIR_RAW" ] || SCRIPT_DIR_RAW="/"
  SCRIPT_DIR=$(CDPATH='' cd -- "$SCRIPT_DIR_RAW" && pwd)
  REPO_ROOT=$(CDPATH='' cd -- "$SCRIPT_DIR/.." && pwd)
  ENTRIES_DIR="$REPO_ROOT/consul/entries"
fi

if [ ! -d "$ENTRIES_DIR" ]; then
  printf 'error: entries directory not found: %s\n' "$ENTRIES_DIR" >&2
  exit 1
fi

# Single ordered manifest: "<phase label>|<baseline filename>".
# Drives both the preflight validation loop and the write loop.
run_manifest() {
  entry_callback="$1"

  while IFS='|' read -r manifest_phase manifest_name; do
    [ -n "$manifest_name" ] || continue
    "$entry_callback" "$manifest_phase" "$manifest_name"
  done <<'BASELINE_MANIFEST'
service-defaults|00-defaults-graphql-router.hcl
service-defaults|00-defaults-inventory-service.hcl
service-defaults|00-defaults-order-service.hcl
service-defaults|00-defaults-payment-service.hcl
service-defaults|00-defaults-pricing-service.hcl
service-defaults|00-defaults-shipping-service.hcl
service-defaults|00-defaults-user-service.hcl
service-intentions|10-intentions-default-deny.hcl
service-intentions|10-intentions-inventory-service.hcl
service-intentions|10-intentions-order-service.hcl
service-intentions|10-intentions-payment-service.hcl
service-intentions|10-intentions-pricing-service.hcl
service-intentions|10-intentions-shipping-service.hcl
service-intentions|10-intentions-user-service.hcl
service-resolver|20-resolver-pricing-service.hcl
service-splitter|30-splitter-pricing-service.hcl
service-router|40-router-pricing-service.hcl
BASELINE_MANIFEST
}

validate_entry() {
  entry_phase="$1"
  entry_name="$2"
  entry_file="$ENTRIES_DIR/$entry_name"

  if [ ! -e "$entry_file" ]; then
    printf 'error: missing required baseline entry for %s: %s\n' "$entry_phase" "$entry_file" >&2
    exit 1
  fi
  if [ ! -f "$entry_file" ]; then
    printf 'error: expected regular file for %s: %s\n' "$entry_phase" "$entry_file" >&2
    exit 1
  fi
  if [ ! -r "$entry_file" ]; then
    printf 'error: baseline entry not readable for %s: %s\n' "$entry_phase" "$entry_file" >&2
    exit 1
  fi
}

apply_entry() {
  entry_phase="$1"
  entry_name="$2"
  entry_file="$ENTRIES_DIR/$entry_name"

  printf 'Applying [%s] %s\n' "$entry_phase" "$entry_name"
  "$CONSUL_BIN" config write "$entry_file"
}

# Preflight: validate every required entry before issuing any write.
run_manifest validate_entry

CONSUL_BIN="${CONSUL_BIN:-consul}"
if ! command -v "$CONSUL_BIN" >/dev/null 2>&1; then
  printf 'error: consul executable not found: %s\n' "$CONSUL_BIN" >&2
  exit 127
fi

# Apply the same manifest in the same order, failing fast on the first error.
run_manifest apply_entry
