import { useState } from 'react';
import type { ServiceCheck } from '../types';
import { CHECK_INTERVAL } from '../config/constants';
import { RIM, bearing, distance, point } from './scope';

const PLANE =
  'M0-12 2-4 12 3V5.5L2 3 1.4 8.500 4.500 11V12.500L0 11.300-4.500 12.500V11L-1.400 8.500-2 3-12 5.500V3L-2-4Z';
const RINGS = [
  { ms: 100, label: '100 ms' },
  { ms: 300, label: '300 ms' },
  { ms: 1000, label: '1 s' },
  { ms: 3000, label: '3 s' },
];

/** One turn per check cycle. Mounted again for each cycle, so it always starts from the top. */
function Sweep({ since }: { since: number }) {
  const [elapsed] = useState(() => Math.max(0, Date.now() - since));
  return <div className="sweep" style={{ animationDuration: `${CHECK_INTERVAL}ms`, animationDelay: `-${elapsed}ms` }} />;
}

interface RadarProps {
  services: ServiceCheck[];
  trails: Record<number, number[]>;
  cycle: number;
  selected: number | null;
  onSelect: (id: number | null) => void;
}

export default function Radar({ services, trails, cycle, selected, onSelect }: RadarProps) {
  return (
    <div className="scope">
      <div className="scope-stage">
        {cycle > 0 && <Sweep key={cycle} since={cycle} />}
        <svg viewBox="-500 -340 1000 680" aria-hidden="true">
          <circle r={RIM} className="rim" />
          {RINGS.map(({ ms, label }) => (
            <g key={ms}>
              <circle r={distance(ms)} className="ring" />
              <text y={-distance(ms) - 5} className="ring-label">{label}</text>
            </g>
          ))}
          <path d="M-7 0H7M0-7V7" className="centre" />

          {services.map((service, i) => {
            const angle = bearing(i, services.length);
            const down = service.currentStatus === 'Down';
            const at = service.responseMs === null ? RIM : distance(service.responseMs);
            const [x, y] = point(angle, at);
            const [rimX, rimY] = point(angle, RIM);
            const [labelX, labelY] = point(angle, RIM + (down ? 24 : 14));
            const state = down ? 'down' : service.responseMs === null ? 'waiting' : 'up';
            return (
              <g
                key={service.id}
                className={`contact ${state} ${selected === service.id ? 'selected' : ''}`}
                onPointerEnter={() => onSelect(service.id)}
                onPointerLeave={(e) => e.pointerType === 'mouse' && onSelect(null)}
              >
                <line x1={x} y1={y} x2={rimX} y2={rimY} className="leader" />
                {(trails[service.id] ?? []).slice(0, -1).map((ms, n) => {
                  const [tx, ty] = point(angle, distance(ms));
                  return <circle key={n} cx={tx} cy={ty} r={1.5 + n * 0.5} className="trail" />;
                })}
                <g className="marker" style={{ transform: `translate(${x}px, ${y}px)` }}>
                  <circle key={service.lastCheckedAt} r="8" className="ping" />
                  <circle r="20" className="hit" />
                  {down ? <path d="M-8-8 8 8M8-8-8 8" className="cross" /> : <path d={PLANE} transform={`rotate(${angle - 90})`} className="plane" />}
                </g>
                <text x={labelX} y={labelY} textAnchor={labelX < 0 ? 'end' : 'start'} className="name">
                  {service.name}
                  <tspan x={labelX} dy="17" className="reading">{reading(service)}</tspan>
                </text>
              </g>
            );
          })}
        </svg>
      </div>
    </div>
  );
}

function reading(service: ServiceCheck): string {
  if (service.currentStatus === 'Down') return 'No reply';
  return service.responseMs === null ? 'Waiting' : `${service.responseMs} ms`;
}
