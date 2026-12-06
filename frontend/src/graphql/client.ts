import { createClient, fetchExchange, type Exchange } from 'urql';

export const DEMO_SKU = 'rubber-duck';

export function createMeshClient(exchanges: Exchange[] = [fetchExchange]) {
  return createClient({
    url: '/api/graphql',
    requestPolicy: 'network-only',
    preferGetMethod: false,
    exchanges,
  });
}
