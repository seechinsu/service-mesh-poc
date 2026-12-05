#!/usr/bin/env bash
set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/.."

COSMO_TELEMETRY_DISABLED=true DO_NOT_TRACK=1 \
  npx --yes wgc@0.136.2 router compose -i router/graph.yaml -o router/router.json

# wgc embeds the composed API SDL directly, without Apollo @join metadata.
node --input-type=module <<'NODE'
import { readFileSync, writeFileSync } from 'node:fs';

const configPath = 'router/router.json';
const config = JSON.parse(readFileSync(configPath, 'utf8'));
const schema = config.engineConfig?.graphqlSchema;
if (typeof schema !== 'string' || !schema.trim()) {
  throw new Error(`${configPath} has no composed API schema`);
}

writeFileSync('router/supergraph.graphql', `${schema.trimEnd()}\n`);
writeFileSync(configPath, `${JSON.stringify(config, null, 2)}\n`);
NODE
