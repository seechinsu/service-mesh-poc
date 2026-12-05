#!/usr/bin/env bash
# Step 1 gate: validate the control plane and active Envoy xDS before Java exists.
set -euo pipefail
cd "$(dirname "${BASH_SOURCE[0]}")/.."

name="mesh-compat-$$-$RANDOM"
network="$name-net"
agent="$name-consul"
proxy="$name-envoy"
image="service-mesh-poc:$name"
consul_image="hashicorp/consul:2.1.1"

cleanup() {
  local status=$?
  if (( status != 0 )); then
    docker logs --tail 25 "$agent" >&2 || true
    docker logs --tail 25 "$proxy" >&2 || true
  fi
  docker rm -fv "$proxy" "$agent" >/dev/null 2>&1 || true
  docker network rm "$network" >/dev/null 2>&1 || true
  docker image rm "$image" >/dev/null 2>&1 || true
}
trap cleanup EXIT

docker build -f docker/envoy.Dockerfile -t "$image" .
docker run --rm --entrypoint /usr/bin/id "$image" -u | grep -Ex '[1-9][0-9]*'
docker run --rm --entrypoint /usr/local/bin/envoy "$image" --version 2>&1 | grep -F '/1.40.2/'
docker network create --internal --subnet 10.77.0.0/24 "$network" >/dev/null
docker run -d --name "$agent" --network "$network" --ip 10.77.0.10 \
  -v "$PWD/consul/agent:/consul/agent:ro" \
  -v "$PWD/consul/entries:/pilot/entries:ro" \
  -v "$PWD/consul/scenarios:/pilot/scenarios:ro" \
  -v "$PWD/scripts/apply-baseline.sh:/pilot/apply-baseline.sh:ro" \
  "$consul_image" agent -dev -config-dir=/consul/agent >/dev/null
docker exec "$agent" consul version
docker exec "$agent" sh -eu -c '
  for i in $(seq 1 25); do
    if curl -fsS --max-time 1 http://127.0.0.1:8500/v1/status/leader |
       jq -e "length > 0" >/dev/null &&
       curl -fsS --max-time 1 http://127.0.0.1:8500/v1/connect/ca/roots |
       jq -e ".Roots | length > 0" >/dev/null; then
      exit 0
    fi
    sleep 1
  done
  echo "Consul did not elect a leader and initialize its Connect CA" >&2
  exit 1
'
docker exec "$agent" sh /pilot/apply-baseline.sh /pilot/entries
docker exec "$agent" consul config write /pilot/scenarios/intentions-inventory-deny-order.hcl
docker exec "$agent" consul config write /pilot/scenarios/splitter-pricing-v1-only.hcl
docker exec "$agent" sh /pilot/apply-baseline.sh /pilot/entries

# The pilot uses the real inventory registration and its advertised IP. No
# business server is needed for the inbound listener or leaf certificate.
docker run -d --name "$proxy" --network "$network" --ip 10.77.0.21 \
  "$image" -sidecar-for=inventory-service \
  -http-addr=http://10.77.0.10:8500 -grpc-addr=http://10.77.0.10:8502 \
  -admin-bind=127.0.0.1:19000 -- --concurrency 1 >/dev/null

docker run --rm --network "container:$proxy" --entrypoint /bin/sh "$consul_image" -eu -c '
  admin=http://127.0.0.1:19000
  for i in $(seq 1 25); do
    if curl -fsS --max-time 1 "$admin/config_dump" |
       jq -e '"'"'
         any(.configs[].dynamic_listeners[]?.active_state.listener;
           .address.socket_address.port_value == 21000 and
           any(.. | strings; . == "envoy.filters.http.rbac") and
           any(.. | strings; . == "/inventory.InventoryService/GetStock"))
       '"'"' >/dev/null &&
       curl -fsS --max-time 1 "$admin/certs?format=json" |
       jq -e '"'"'
         any(.. | strings; startswith("spiffe://") and endswith("/svc/inventory-service"))
       '"'"' >/dev/null; then
      echo "Active inventory mTLS inbound listener, gRPC method RBAC, and SPIFFE leaf verified."
      exit 0
    fi
    sleep 1
  done
  echo "Expected inventory listener, RBAC rule, or SPIFFE leaf not loaded" >&2
  exit 1
'
