import { resolve, sep } from 'node:path';

const graphqlPath = '/api/graphql';
const routerUrl = `http://127.0.0.1:3002${graphqlPath}`;
const forwardedHeaders = ['content-type', 'X-Canary', 'X-Demo-Id', 'X-Fail-First'];

export function createHandler(
  distDir = resolve(import.meta.dir, 'dist'),
  fetchUpstream: (url: string, init: BunFetchRequestInit) => Promise<Response> = fetch,
) {
  const index = Bun.file(resolve(distDir, 'index.html'));

  return async (request: Request): Promise<Response> => {
    const { pathname } = new URL(request.url);
    if (pathname === graphqlPath) {
      if (request.method !== 'POST') {
        return new Response('Method not allowed', { status: 405, headers: { Allow: 'POST' } });
      }
      const headers = new Headers();
      for (const name of forwardedHeaders) {
        const value = request.headers.get(name);
        if (value !== null) headers.set(name, value);
      }
      try {
        return await fetchUpstream(routerUrl, {
          method: request.method,
          headers,
          body: request.body,
          redirect: 'manual',
          decompress: false,
        });
      } catch {
        return new Response('GraphQL router unavailable', { status: 502 });
      }
    }
    if (request.method !== 'GET' && request.method !== 'HEAD') {
      return new Response('Method not allowed', { status: 405, headers: { Allow: 'GET, HEAD' } });
    }

    let decoded: string;
    try {
      decoded = decodeURIComponent(pathname);
    } catch {
      return new Response('Invalid path', { status: 400 });
    }
    if (decoded.includes('\0')) return new Response('Invalid path', { status: 400 });
    const path = resolve(distDir, `.${decoded}`);
    if (path !== distDir && !path.startsWith(`${distDir}${sep}`)) {
      return new Response('Not found', { status: 404 });
    }
    const asset = Bun.file(path);
    const file = await asset.exists() ? asset : index;
    return new Response(request.method === 'HEAD' ? null : file, {
      headers: { 'Content-Type': file.type },
    });
  };
}

if (import.meta.main) {
  const server = Bun.serve({
    hostname: process.env.FRONTEND_HOST || '0.0.0.0',
    port: 3000,
    development: false,
    fetch: createHandler(),
  });
  console.log(`Frontend listening on ${server.hostname}:${server.port}`);
}
