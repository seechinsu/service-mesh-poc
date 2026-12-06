import { CanaryLab } from './components/CanaryLab';
import { ResilienceLab } from './components/ResilienceLab';
import { SecurityLab } from './components/SecurityLab';
import { TopologyGraph } from './components/TopologyGraph';

const views = [
  ['topology', 'Federated topology', TopologyGraph],
  ['canary', 'Canary lab', CanaryLab],
  ['security', 'Security lab', SecurityLab],
  ['resilience', 'Resilience lab', ResilienceLab],
] as const;

export function App() {
  return (
    <main className="mx-auto max-w-6xl p-4 sm:p-8">
      <header className="mb-6">
        <h1 className="text-3xl font-bold">Service Mesh POC</h1>
        <p className="mt-1 text-slate-300">GraphQL Federation · Consul · Envoy · gRPC</p>
        <nav aria-label="Demo views" className="mt-3 flex flex-wrap gap-x-4 gap-y-1 text-teal-200 underline">
          {views.map(([id, title]) => <a key={id} href={`#${id}`}>{title}</a>)}
        </nav>
      </header>
      <div className="grid gap-4 lg:grid-cols-3">
        {views.map(([id, title, View]) => (
          <section id={id} key={id} aria-labelledby={`${id}-title`} className={`rounded-lg border border-slate-700 bg-slate-900 p-4 ${id === 'resilience' ? 'col-span-full' : ''}`}>
            <h2 id={`${id}-title`} className="mb-3 text-xl font-semibold">{title}</h2>
            <View />
          </section>
        ))}
      </div>
    </main>
  );
}
