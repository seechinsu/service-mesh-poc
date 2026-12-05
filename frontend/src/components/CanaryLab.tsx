import { useState } from 'react';
import { useClient } from 'urql';
import { DEMO_SKU } from '../graphql/client';
import { PriceOnlyQuery } from '../graphql/operations';

const sampleSize = 50;
const emptyCounts = { v1: 0, v2: 0, other: 0, failed: 0 };

export function CanaryLab() {
  const client = useClient();
  const [canary, setCanary] = useState(false);
  const [running, setRunning] = useState(false);
  const [counts, setCounts] = useState(emptyCounts);

  async function sample() {
    setRunning(true);
    setCounts(emptyCounts);
    const context = canary ? { fetchOptions: { headers: { 'X-Canary': 'true' } } } : undefined;
    // Identical concurrent queries can be deduplicated by urql. Send one at a time.
    for (let i = 0; i < sampleSize; i++) {
      const { data } = await client.query(PriceOnlyQuery, { sku: DEMO_SKU, scenario: 'NORMAL' }, context).toPromise();
      const version = data?.priceOnly?.version;
      const key = version === 'v1' || version === 'v2' ? version : version ? 'other' : 'failed';
      setCounts((previous) => ({ ...previous, [key]: previous[key] + 1 }));
    }
    setRunning(false);
  }

  return (
    <>
      <p className="mb-3 text-sm text-slate-300">Without a header the mesh splits traffic 80/20. These bars count the versions actually returned.</p>
      <label className="mb-3 flex items-center gap-2">
        <input type="checkbox" checked={canary} disabled={running} onChange={(event) => {
          setCanary(event.target.checked);
          setCounts(emptyCounts);
        }} />
        X-Canary: true (100% v2 path)
      </label>
      <button onClick={sample} disabled={running}>Run 50 price requests</button>
      <div className="mt-3 space-y-2">
        {(['v1', 'v2'] as const).map((version) => (
          <div key={version}>
            <label htmlFor={`count-${version}`}>{version}: {counts[version]}</label>
            <meter id={`count-${version}`} min={0} max={sampleSize} value={counts[version]} className="block h-4 w-full" />
          </div>
        ))}
        <p role="status" className="text-sm text-slate-300">{counts.v1 + counts.v2 + counts.other + counts.failed}/{sampleSize} complete · Other version: {counts.other} · Failed: {counts.failed}</p>
      </div>
    </>
  );
}
