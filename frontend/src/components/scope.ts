import type { ServiceCheck } from '../types';

/** Geometry of the radar. Distance from the centre is the response time, on a log scale. */
export const RIM = 300;
const FASTEST = 30;
const SLOWEST = 5000; // a check gives up after 5 seconds

export function distance(ms: number): number {
  const clamped = Math.min(Math.max(ms, FASTEST), SLOWEST);
  return 40 + (Math.log(clamped / FASTEST) / Math.log(SLOWEST / FASTEST)) * (RIM - 40);
}

/** Each service keeps its own bearing, spread evenly from the top. In degrees, 0 is to the right. */
export function bearing(index: number, count: number): number {
  return ((index + 0.5) * 360) / count - 90;
}

export function point(degrees: number, radius: number): [number, number] {
  const rad = (degrees * Math.PI) / 180;
  return [Math.cos(rad) * radius, Math.sin(rad) * radius];
}

/** Checks of one cycle arrive within a few seconds of each other. */
const SAME_CYCLE = 20_000;

/** When the latest cycle started: the oldest check that is close to the newest one. */
export function latestCycle(services: ServiceCheck[]): number {
  const times = services.flatMap((s) => (s.lastCheckedAt ? [Date.parse(s.lastCheckedAt)] : []));
  const newest = Math.max(0, ...times);
  return Math.min(newest, ...times.filter((t) => newest - t < SAME_CYCLE));
}
