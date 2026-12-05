#!/bin/sh
# Apply shared Consul CE 2.1.1 baseline config entries in dependency order:
#   service-defaults -> service-intentions -> service-resolver -> service-splitter -> service-router
#
# Intended to run as POSIX sh both on a host and inside hashicorp/consul:2.1.1
# (for example: sh /scripts/apply-baseline.sh /consul/entries).
# Honors standard Consul CLI environment variables (CONSUL_HTTP_ADDR,
# CONSUL_HTTP_TOKEN, CONSUL_CACERT, etc.) without assuming Docker, a host
# address, or credentials. Never applies files from consul/scenarios/.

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

Arguments:
  ENTRIES_DIR   Directory containing baseline *.hcl entries.
                Defaults to $ENTRIES_DIR if set, otherwise <repo>/consul/entries.
                Scenario replacements in consul/scenarios/ are never applied.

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

CONSUL_BIN="${CONSUL_BIN:-consul}"
if ! command -v "$CONSUL_BIN" >/dev/null 2>&1; then
  printf 'error: consul executable not found: %s\n' "$CONSUL_BIN" >&2
  exit 127
fi

apply_phase() {
  phase_label="$1"
  prefix="$2"
  matched=0

  for entry in "$ENTRIES_DIR"/"$prefix"*.hcl; do
    if [ ! -e "$entry" ]; then
      continue
    fi
    if [ ! -f "$entry" ]; then
      printf 'error: expected regular file for %s: %s\n' "$phase_label" "$entry" >&2
      exit 1
    fi
    matched=1
    printf 'Applying [%s] %s\n' "$phase_label" "${entry##*/}"
    "$CONSUL_BIN" config write "$entry"
  done

  if [ "$matched" -eq 0 ]; then
    printf 'error: no %s entries matching %s*.hcl in %s\n' "$phase_label" "$prefix" "$ENTRIES_DIR" >&2
    exit 1
  fi
}

apply_phase "service-defaults"   "00-defaults-"
apply_phase "service-intentions" "10-intentions-"
apply_phase "service-resolver"   "20-resolver-"
apply_phase "service-splitter"   "30-splitter-"
apply_phase "service-router"     "40-router-"
