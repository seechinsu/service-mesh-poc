import { useState } from 'react';
import { useClient, type OperationResult } from 'urql';
import type { PriceOnlyQuery as PriceOnlyData, PricingScenario } from '../gql/graphql';
import { DEMO_SKU } from '../graphql/client';
import { PriceOnlyQuery } from '../graphql/operations';
import { GraphqlErrors } from './GraphqlErrors';

const scenarios = {
  CONTROL: 'No retry',
  RETRY: 'Mesh retry',
  SLOW: 'Mesh deadline',
} satisfies Record<Exclude<PricingScenario, 'NORMAL'>, string>;

function Trial({ scenario }: { scenario: keyof typeof scenarios }) {
  const client = useClient();
  const [running, setRunning] = useState(false);
  const [result, setResult] = useState<OperationResult<PriceOnlyData>>();
  const price = result?.data?.priceOnly;

  async function run() {
    setRunning(true);
    setResult(undefined);
    const demoId = Array.from(crypto.getRandomValues(new Uint8Array(16)), (byte) => byte.toString(16).padStart(2, '0')).join('');
    setResult(await client.query(PriceOnlyQuery, { sku: DEMO_SKU, scenario }, {
      fetchOptions: { headers: { 'X-Demo-Id': demoId, 'X-Fail-First': '1' } },
    }).toPromise());
    setRunning(false);
  }

  return (
    <div className="rounded border border-slate-700 p-3">
      <button onClick={run} disabled={running}>{scenario}</button>
      <p className="my-1 text-sm text-slate-300">{scenarios[scenario]}</p>
      {running && <p role="status">Waiting for the mesh…</p>}
      {result && (
        <>
          <p>Version: {price?.version ?? '—'}</p>
          {price && !result.error && <p>grpcStatus: OK · attempt: {price.attempt} · latencyMs: {price.latencyMs}</p>}
          <GraphqlErrors error={result.error} />
        </>
      )}
    </div>
  );
}

export function ResilienceLab() {
  return (
    <div className="grid gap-3 md:grid-cols-3">
      <Trial scenario="CONTROL" />
      <Trial scenario="RETRY" />
      <Trial scenario="SLOW" />
    </div>
  );
}
