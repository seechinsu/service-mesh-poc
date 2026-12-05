import { afterEach, expect, test } from 'bun:test';
import { cleanup, fireEvent, render, screen, waitFor, within } from '@testing-library/react';
import { print } from 'graphql';
import type { ReactNode } from 'react';
import { makeResult, Provider, type Exchange, type ExecutionResult, type Operation } from 'urql';
import { delay, filter, fromValue, map, mergeMap, pipe, takeUntil } from 'wonka';
import { CanaryLab } from '../src/components/CanaryLab';
import { ResilienceLab } from '../src/components/ResilienceLab';
import { SecurityLab } from '../src/components/SecurityLab';
import { TopologyGraph } from '../src/components/TopologyGraph';
import type { FederatedTopologyQuery, QuoteDetailsFragment, SecurityQuoteQuery } from '../src/gql/graphql';
import { createMeshClient } from '../src/graphql/client';

const quote = {
  sku: 'rubber-duck',
  totalCents: 2_499,
  stock: { stock: 42, latencyMs: 0 },
  price: { version: 'v2', latencyMs: 6 },
  shipping: { carrier: 'Duck Express', latencyMs: 11, inventoryLatencyMs: 3 },
  payment: { status: 'AUTHORIZED', latencyMs: 4 },
} satisfies QuoteDetailsFragment;

function renderLab(view: ReactNode, respond: (operation: Operation) => ExecutionResult) {
  const requests: Operation[] = [];
  const mockExchange: Exchange = () => (operations$) => pipe(
    operations$,
    filter((operation) => operation.kind !== 'teardown'),
    mergeMap((operation) => pipe(
      fromValue(operation),
      delay(0),
      takeUntil(pipe(operations$, filter((next) => next.kind === 'teardown' && next.key === operation.key))),
      map(() => {
        requests.push(operation);
        return makeResult(operation, respond(operation));
      }),
    )),
  );
  render(<Provider value={createMeshClient([mockExchange])}>{view}</Provider>);
  return requests;
}

function headers(operation: Operation) {
  const options = operation.context.fetchOptions;
  return new Headers((typeof options === 'function' ? options() : options)?.headers);
}

afterEach(cleanup);

test('topology renders both subgraphs and the quote hops from one federated query', async () => {
  const data = {
    user: { id: 'u-1', name: 'Alice Duckworth', tier: 'STANDARD', quote },
  } satisfies FederatedTopologyQuery;
  const requests = renderLab(<TopologyGraph />, () => ({ data }));

  expect(await screen.findByText('Alice Duckworth · STANDARD')).toBeDefined();
  for (const text of ['42 in stock', 'v2', 'Duck Express', 'AUTHORIZED', 'rubber-duck · total: 2499 cents', '0 ms', '3 ms', '6 ms', '11 ms', '4 ms']) {
    expect(screen.getByText(text)).toBeDefined();
  }
  expect(requests).toHaveLength(1);
  const [operation] = requests;
  expect(print(operation.query)).toMatch(/user\(id: \$userId\) \{\s+id\s+name\s+tier\s+quote\(sku: \$sku\)/);
  expect(operation.variables).toEqual({ userId: 'u-1', sku: 'rubber-duck' });
  expect(operation.context.url).toBe('/api/graphql');
  expect(operation.context.preferGetMethod).toBe(false);
  expect(operation.context.requestPolicy).toBe('network-only');
  expect([...headers(operation)]).toEqual([]);
});

test('canary toggle sends only X-Canary: true and counts each of the 50 actual responses per run', async () => {
  let responseIndex = 0;
  const requests = renderLab(<CanaryLab />, () => ({
    data: { priceOnly: { version: responseIndex++ % 2 === 0 ? 'v2' : 'v1', attempt: 1, latencyMs: 2 } },
  }));
  const run = screen.getByRole<HTMLButtonElement>('button', { name: 'Run 50 price requests' });

  fireEvent.click(run);
  await waitFor(() => expect(run.disabled).toBe(false));
  expect(requests).toHaveLength(50);
  expect(screen.getByText('v1: 25')).toBeDefined();
  expect(screen.getByText('v2: 25')).toBeDefined();

  fireEvent.click(screen.getByRole('checkbox', { name: 'X-Canary: true (100% v2 path)' }));
  fireEvent.click(run);
  await waitFor(() => expect(run.disabled).toBe(false));
  expect(requests).toHaveLength(100);
  // Even on the canary path, the UI displays what the mock returned, not the advertised route.
  expect(screen.getByText('v1: 25')).toBeDefined();
  expect(screen.getByText('v2: 25')).toBeDefined();
  requests.forEach((operation, i) => {
    expect(operation.variables).toEqual({ sku: 'rubber-duck', scenario: 'NORMAL' });
    expect(operation.context.requestPolicy).toBe('network-only');
    expect([...headers(operation)]).toEqual(i < 50 ? [] : [['x-canary', 'true']]);
  });
});

test('security displays the allowed quote and PERMISSION_DENIED from the mutation extensions', async () => {
  const data = { quote } satisfies SecurityQuoteQuery;
  const requests = renderLab(<SecurityLab />, (operation) => operation.kind === 'query' ? { data } : ({
    errors: [{
      message: 'Stock deletion was rejected',
      extensions: { grpcStatus: 'PERMISSION_DENIED', service: 'inventory-service', attempt: 1, latencyMs: 0 },
    }],
  }));

  fireEvent.click(screen.getByRole('button', { name: 'Run quote' }));
  expect(await screen.findByText('rubber-duck · stock: 42 · total: 2499 cents')).toBeDefined();
  expect(screen.queryByRole('alert')).toBeNull();
  fireEvent.click(screen.getByRole('button', { name: 'Run deleteInventory' }));
  const result = within(await screen.findByRole('alert'));
  for (const text of ['PERMISSION_DENIED', 'inventory-service', 'attempt:', '1', 'latencyMs:', '0']) {
    expect(result.getByText(text)).toBeDefined();
  }
  expect(requests.map(({ kind }) => kind)).toEqual(['query', 'mutation']);
  expect(print(requests[1].query)).toContain('deleteInventory(sku: $sku)');
  for (const operation of requests) {
    expect(operation.context.requestPolicy).toBe('network-only');
    expect([...headers(operation)]).toEqual([]);
  }
});

test('resilience shows CONTROL, RETRY and SLOW outcomes without client retries', async () => {
  const requests = renderLab(<ResilienceLab />, ({ variables }) => {
    if (variables?.scenario === 'RETRY') {
      return { data: { priceOnly: { version: 'v1', attempt: 2, latencyMs: 31 } } };
    }
    return { errors: [{
      message: 'Pricing call failed',
      extensions: variables?.scenario === 'CONTROL'
        ? { grpcStatus: 'UNAVAILABLE', service: 'pricing-service', attempt: 1, latencyMs: 5 }
        : { grpcStatus: 'DEADLINE_EXCEEDED', service: 'pricing-service', latencyMs: 2_004 },
    }] };
  });

  const control = screen.getByRole<HTMLButtonElement>('button', { name: 'CONTROL' });
  fireEvent.click(control);
  const controlError = within(await screen.findByRole('alert'));
  expect(controlError.getByText('UNAVAILABLE')).toBeDefined();
  expect(controlError.getByText('1')).toBeDefined();
  expect(controlError.getByText('5')).toBeDefined();
  fireEvent.click(screen.getByRole('button', { name: 'RETRY' }));
  expect(await screen.findByText('grpcStatus: OK · attempt: 2 · latencyMs: 31')).toBeDefined();
  expect(screen.getByText('Version: v1')).toBeDefined();
  fireEvent.click(screen.getByRole('button', { name: 'SLOW' }));
  expect(await screen.findByText('DEADLINE_EXCEEDED')).toBeDefined();
  expect(screen.getByText('2004')).toBeDefined();
  fireEvent.click(control);
  await waitFor(() => expect(control.disabled).toBe(false));

  expect(requests.map(({ variables }) => variables)).toEqual(
    ['CONTROL', 'RETRY', 'SLOW', 'CONTROL'].map((scenario) => ({ sku: 'rubber-duck', scenario })),
  );
  const ids = new Set<string | null>();
  for (const operation of requests) {
    const requestHeaders = headers(operation);
    expect([...requestHeaders.keys()]).toEqual(['x-demo-id', 'x-fail-first']);
    expect(requestHeaders.get('x-fail-first')).toBe('1');
    const id = requestHeaders.get('x-demo-id');
    expect(id).toMatch(/^[A-Za-z0-9._-]{1,64}$/);
    ids.add(id);
    expect(operation.context.requestPolicy).toBe('network-only');
  }
  expect(ids.size).toBe(4);
});
