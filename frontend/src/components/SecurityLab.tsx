import { useMutation, useQuery } from 'urql';
import { DEMO_SKU } from '../graphql/client';
import { DeleteInventoryMutation, SecurityQuoteQuery } from '../graphql/operations';
import { GraphqlErrors } from './GraphqlErrors';

export function SecurityLab() {
  const variables = { sku: DEMO_SKU };
  const [quote, runQuote] = useQuery({ query: SecurityQuoteQuery, variables, pause: true });
  const [deletion, deleteStock] = useMutation(DeleteInventoryMutation);

  return (
    <>
      <p className="mb-3 text-sm text-slate-300">Mesh policy permits stock reads, but denies DeleteStock.</p>
      <div className="space-y-3">
        <div>
          <button onClick={() => runQuote()} disabled={quote.fetching}>Run quote</button>
          {quote.fetching ? <p role="status">Fetching quote…</p> : quote.data?.quote && (
            <p>{quote.data.quote.sku} · stock: {quote.data.quote.stock?.stock ?? '—'} · total: {quote.data.quote.totalCents ?? '—'} cents</p>
          )}
          <GraphqlErrors error={quote.error} />
        </div>
        <div>
          <button onClick={() => deleteStock(variables)} disabled={deletion.fetching}>Run deleteInventory</button>
          {deletion.fetching ? <p role="status">Deleting inventory…</p> : deletion.data?.deleteInventory && (
            <p>Deleted: {String(deletion.data.deleteInventory.deleted)} · {deletion.data.deleteInventory.latencyMs} ms</p>
          )}
          <GraphqlErrors error={deletion.error} />
        </div>
      </div>
    </>
  );
}
