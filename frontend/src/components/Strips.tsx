import type { ServiceCheck } from '../types';

const time = (iso: string | null) =>
  iso ? new Date(iso).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit', second: '2-digit', hour12: false }) : '--:--:--';

interface StripsProps {
  services: ServiceCheck[];
  selected: number | null;
  onSelect: (id: number | null) => void;
}

/** Flight strips: the same services as on the radar, as a readable list. */
export function Strips({ services, selected, onSelect }: StripsProps) {
  return (
    <ul className="strips">
      {services.map((service) => {
        const down = service.currentStatus === 'Down';
        return (
          <li key={service.id}>
            <a
              href={service.url}
              target="_blank"
              rel="noopener noreferrer"
              className={`strip ${down ? 'down' : ''} ${selected === service.id ? 'selected' : ''}`}
              onPointerEnter={() => onSelect(service.id)}
              onPointerLeave={() => onSelect(null)}
              onFocus={() => onSelect(service.id)}
              onBlur={() => onSelect(null)}
            >
              <span className="strip-status">{down ? 'Down' : service.currentStatus === 'Operational' ? 'Up' : service.currentStatus}</span>
              <span className="strip-name">{service.name}</span>
              <span className="strip-data">{service.responseMs === null ? '–' : `${service.responseMs} ms`}</span>
              <time className="strip-data" dateTime={service.lastCheckedAt ?? undefined}>{time(service.lastCheckedAt)}</time>
            </a>
          </li>
        );
      })}
    </ul>
  );
}

/** Every check that arrived while the page was open, newest first. */
export function RadioLog({ log }: { log: ServiceCheck[] }) {
  return (
    <section className="log">
      <h2>Radio log</h2>
      {log.length === 0 ? (
        <p>Listening. The next check arrives within a minute.</p>
      ) : (
        <ol>
          {log.map((check) => (
            <li key={`${check.id}-${check.lastCheckedAt}`} className={check.currentStatus === 'Down' ? 'down' : ''}>
              <time>{time(check.lastCheckedAt)}</time> {check.name}
              {check.responseMs === null ? ' did not reply' : ` answered in ${check.responseMs} ms`}
            </li>
          ))}
        </ol>
      )}
    </section>
  );
}
