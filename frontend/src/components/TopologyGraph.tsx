import { useState, type ReactNode } from 'react';
import { useQuery } from 'urql';
import { DEMO_SKU } from '../graphql/client';
import { FederatedTopologyQuery } from '../graphql/operations';
import { GraphqlErrors } from './GraphqlErrors';

const users = [
  ['u-1', 'Alice Duckworth (STANDARD)'],
  ['u-2', 'Bob Mallard (CANARY)'],
  ['u-3', 'Charlie Drake (STANDARD)'],
];

function Hop({ name, detail, latencyMs, children }: {
  name: string;
  detail?: string;
  latencyMs?: number;
  children?: ReactNode;
}) {
  return (
    <li className="my-1">
      <span className="font-medium">{name}</span>
      <span className={`ml-2 rounded px-2 py-0.5 text-xs ${detail ? 'bg-teal-950 text-teal-200' : 'bg-slate-700'}`}>
        {detail ? 'OK' : 'No result'}
      </span>
      {detail && <span className="ml-2 text-slate-300">{detail}</span>}
      {latencyMs !== undefined && <span className="ml-2 font-mono text-slate-300">{latencyMs} ms</span>}
      {children && <ul className="ml-3 border-l border-slate-600 pl-3">{children}</ul>}
    </li>
  );
}

export function TopologyGraph() {
  const [userId, setUserId] = useState(users[0][0]);
  const [{ data, error, fetching }, refresh] = useQuery({
    query: FederatedTopologyQuery,
    variables: { userId, sku: DEMO_SKU },
  });
  const user = data?.user;
  const quote = user?.quote;

  return (
    <>
      <div className="flex flex-wrap items-center gap-3">
        <label>
          User
          <select value={userId} onChange={(event) => setUserId(event.target.value)} className="ml-2 rounded bg-slate-800 p-2">
            {users.map(([id, label]) => <option key={id} value={id}>{label}</option>)}
          </select>
        </label>
        <button onClick={() => refresh()} disabled={fetching}>Refresh quote</button>
      </div>
      {fetching ? <p role="status">Loading federated quote…</p> : (
        <>
          <p className="mt-3 font-semibold">Cosmo Router</p>
          <ul className="ml-3 border-l border-slate-600 pl-3">
            <Hop name="user-service" detail={user ? `${user.name} · ${user.tier}` : undefined} />
            <Hop name="order-service" detail={quote ? `${quote.sku} · total: ${quote.totalCents ?? '—'} cents` : undefined}>
              {quote && (
                <>
                  <Hop name="inventory" detail={quote.stock ? `${quote.stock.stock} in stock` : undefined} latencyMs={quote.stock?.latencyMs} />
                  <Hop name="pricing" detail={quote.price?.version} latencyMs={quote.price?.latencyMs} />
                  <Hop name="shipping" detail={quote.shipping?.carrier} latencyMs={quote.shipping?.latencyMs}>
                    {quote.shipping && <Hop name="inventory" detail="Stock lookup" latencyMs={quote.shipping.inventoryLatencyMs} />}
                  </Hop>
                  <Hop name="payment" detail={quote.payment?.status} latencyMs={quote.payment?.latencyMs} />
                </>
              )}
            </Hop>
          </ul>
          <GraphqlErrors error={error} />
        </>
      )}
      <p className="mt-2 text-xs text-slate-400">Only the gRPC hops report latency in the quote.</p>
    </>
  );
}
