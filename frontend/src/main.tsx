import { createRoot } from 'react-dom/client';
import { Provider } from 'urql';
import { App } from './App';
import { createMeshClient } from './graphql/client';
import './index.css';

const client = createMeshClient();

createRoot(document.getElementById('root')!).render(
  <Provider value={client}>
    <App />
  </Provider>,
);
