import type { CombinedError } from 'urql';

const fields = ['grpcStatus', 'service', 'attempt', 'latencyMs'] as const;

export function GraphqlErrors({ error }: { error?: CombinedError }) {
  if (!error) return null;

  return (
    <ul role="alert" className="mt-3 space-y-2 text-sm text-rose-200">
      {error.networkError && <li>{error.networkError.message}</li>}
      {error.graphQLErrors.map(({ message, extensions }, index) => (
        <li key={index} className="rounded bg-rose-950/50 p-3">
          <p>{message}</p>
          <dl className="mt-1 font-mono">
            {fields.map((field) => {
              const value = extensions?.[field];
              return (typeof value === 'string' || typeof value === 'number') && (
                <div key={field} className="flex gap-2">
                  <dt>{field}:</dt><dd>{value}</dd>
                </div>
              );
            })}
          </dl>
        </li>
      ))}
    </ul>
  );
}
