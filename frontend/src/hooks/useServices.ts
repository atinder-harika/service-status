import { useCallback, useEffect, useState } from 'react';
import type { ServiceCheck } from '../types';
import { fetchServices } from '../services/api';
import { RECONNECT_DELAY, SOCKET_URL } from '../config/constants';

const LOG_LENGTH = 12;
const TRAIL_LENGTH = 4;

/** Loads all services once, then keeps them current from the WebSocket. */
export function useServices() {
  const [services, setServices] = useState<ServiceCheck[]>([]);
  // Newest first: every check that arrived while the page was open.
  const [log, setLog] = useState<ServiceCheck[]>([]);
  // Earlier response times per service, oldest first.
  const [trails, setTrails] = useState<Record<number, number[]>>({});
  const [live, setLive] = useState(false);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<string | null>(null);

  const refetch = useCallback(async () => {
    try {
      setServices(await fetchServices());
      setError(null);
    } catch (err) {
      setError(err instanceof Error ? err.message : 'The API did not answer');
    } finally {
      setLoading(false);
    }
  }, []);

  useEffect(() => {
    let socket: WebSocket;
    let retry: ReturnType<typeof setTimeout>;

    const connect = () => {
      // Every (re)connect also reloads, so nothing missed while offline stays missing.
      refetch();
      socket = new WebSocket(SOCKET_URL);
      socket.onopen = () => setLive(true);
      socket.onmessage = (event) => {
        const check: ServiceCheck = JSON.parse(event.data);
        setServices((all) =>
          all.some((s) => s.id === check.id) ? all.map((s) => (s.id === check.id ? check : s)) : [...all, check],
        );
        setLog((lines) => [check, ...lines].slice(0, LOG_LENGTH));
        if (check.responseMs !== null) {
          const ms = check.responseMs;
          setTrails((all) => ({ ...all, [check.id]: [...(all[check.id] ?? []), ms].slice(-TRAIL_LENGTH) }));
        }
      };
      socket.onclose = () => {
        setLive(false);
        retry = setTimeout(connect, RECONNECT_DELAY);
      };
    };
    connect();

    return () => {
      clearTimeout(retry);
      socket.onclose = null;
      socket.close();
    };
  }, [refetch]);

  return { services, log, trails, live, loading, error, refetch };
}
