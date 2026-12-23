import { useMemo, useState } from 'react';
import AppActions from '../components/AppActions';
import Radar from '../components/Radar';
import { RadioLog, Strips } from '../components/Strips';
import { latestCycle } from '../components/scope';
import { useServices } from '../hooks/useServices';
import type { ServiceCheck } from '../types';

function headline(services: ServiceCheck[]): string {
  const down = services.filter((s) => s.currentStatus === 'Down');
  if (down.length === 0) return `All ${services.length} services are up`;
  if (down.length <= 3) return `${down.map((s) => s.name).join(', ')} ${down.length === 1 ? 'is' : 'are'} down`;
  return `${down.length} of ${services.length} services are down`;
}

export default function StatusPage() {
  const { services, log, trails, live, loading, error, refetch } = useServices();
  const [selected, setSelected] = useState<number | null>(null);
  const sorted = useMemo(() => [...services].sort((a, b) => a.name.localeCompare(b.name)), [services]);

  if (loading) return <p className="notice" role="status">Contacting the tower…</p>;

  if (error && services.length === 0) {
    return (
      <div className="notice" role="alert">
        <h1>Service Status can't reach its own server</h1>
        <p>{error}. The services themselves may be fine. The page tries again every 10 seconds.</p>
        <button onClick={refetch}>Try again now</button>
      </div>
    );
  }

  return (
    <div className="tower">
      <header>
        <p className="site">Service Status</p>
        <h1 aria-live="polite">{services.length === 0 ? 'No services on the radar yet' : headline(services)}</h1>
        <p className={`link ${live ? 'live' : ''}`}>
          <svg viewBox="0 0 16 16" aria-hidden="true">
            <path d="M8 9v6M5.200 10.800a4 4 0 1 1 5.600 0M3 13A7 7 0 1 1 13 13" />
          </svg>
          {live ? 'Live' : 'Reconnecting'}
        </p>
        <AppActions />
      </header>

      <main>
        <div>
          <Radar services={sorted} trails={trails} cycle={latestCycle(services)} selected={selected} onSelect={setSelected} />
          <p className="legend">
            Each plane is a service. The closer it is to the centre, the faster it answered. One sweep is one round of
            checks, every 60 seconds.
          </p>
        </div>
        <Strips services={sorted} selected={selected} onSelect={setSelected} />
        <RadioLog log={log} />
      </main>

      <footer>
        Built by <a href="https://www.atinder.dev">Atinder Harika</a> with Spring Boot, WebSockets and React.{' '}
        <a href="https://github.com/atinder-harika/service-status">Read the code</a>
      </footer>
    </div>
  );
}
