import { GlobalRegistrator } from '@happy-dom/global-registrator';

// Keep Bun's fetch and Blob implementations for the static/proxy handler tests.
const web = { fetch, Request, Response, Headers, Blob };
GlobalRegistrator.register();
Object.assign(globalThis, web);
