import { expect, test } from 'bun:test';
import { mkdtemp, rm } from 'node:fs/promises';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { createHandler } from '../server';

const origin = 'http://localhost:3000';

test('POST /api/graphql proxies method, body and demo headers, and returns router errors intact', async () => {
  const body = '{"query":"mutation { deleteInventory { deleted } }"}';
  const result = { errors: [{ message: 'Denied', extensions: { grpcStatus: 'PERMISSION_DENIED' } }] };
  let forwarded: Request | undefined;
  const handler = createHandler(undefined, async (url, init) => {
    forwarded = new Request(url, init);
    return Response.json(result);
  });
  const response = await handler(new Request(`${origin}/api/graphql`, {
    method: 'POST',
    headers: {
      'Content-Type': 'application/json',
      'X-Canary': 'true',
      'X-Demo-Id': 'demo-1',
      'X-Fail-First': '1',
      'X-Unrelated': 'not forwarded',
    },
    body,
  }));

  expect(forwarded?.url).toBe('http://127.0.0.1:3002/api/graphql');
  expect(forwarded?.method).toBe('POST');
  expect(await forwarded?.text()).toBe(body);
  expect(Object.fromEntries(forwarded!.headers)).toEqual({
    'content-type': 'application/json', 'x-canary': 'true', 'x-demo-id': 'demo-1', 'x-fail-first': '1',
  });
  expect(await response.json()).toEqual(result);
  expect((await handler(new Request(`${origin}/api/graphql`))).status).toBe(405);
});

test('the static handler serves assets and falls back to the SPA for navigation', async () => {
  const dist = await mkdtemp(join(tmpdir(), 'mesh-spa-'));
  try {
    await Bun.write(join(dist, 'index.html'), '<main>SPA</main>');
    await Bun.write(join(dist, 'bundle.js'), '/* built bundle */');
    const handler = createHandler(dist);
    expect(await (await handler(new Request(`${origin}/bundle.js`))).text()).toBe('/* built bundle */');
    const fallback = await handler(new Request(`${origin}/labs/resilience`));
    expect(fallback.headers.get('content-type')).toContain('text/html');
    expect(await fallback.text()).toBe('<main>SPA</main>');
  } finally {
    await rm(dist, { recursive: true, force: true });
  }
});
