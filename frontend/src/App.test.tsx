import { act, render, screen, within } from '@testing-library/react';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import App from './App';
import { bearing, distance, latestCycle, RIM } from './components/scope';
import { RECONNECT_DELAY } from './config/constants';
import { fetchServices } from './services/api';
import { FakeSocket } from './setupTests';
import type { ServiceCheck } from './types';

vi.mock('./services/api');

const check = (id: number, name: string, responseMs: number | null, at = '2026-12-23T20:00:00Z'): ServiceCheck => ({
  id,
  name,
  url: `https://${name.toLowerCase()}.example`,
  checkType: 'HTTP',
  currentStatus: responseMs === null ? 'Down' : 'Operational',
  lastCheckedAt: at,
  responseMs,
});
const push = (c: ServiceCheck) => act(() => FakeSocket.last.onmessage?.({ data: JSON.stringify(c) }));

describe('status page', () => {
  beforeEach(() => {
    vi.mocked(fetchServices).mockReset().mockResolvedValue([check(1, 'GitHub', 120), check(2, 'Discord', 90)]);
  });
  afterEach(() => vi.useRealTimers());

  it('lists every service with a link, its status and its time', async () => {
    render(<App />);
    expect(screen.getByRole('status')).toHaveTextContent(/contacting/i);
    expect(await screen.findByRole('heading', { level: 1 })).toHaveTextContent('All 2 services are up');
    const strip = screen.getByRole('link', { name: /GitHub/ });
    expect(strip).toHaveAttribute('href', 'https://github.example');
    expect(within(strip).getByText('Up')).toBeInTheDocument();
    expect(within(strip).getByText('120 ms')).toBeInTheDocument();
  });

  it('updates from the socket without asking the API again', async () => {
    render(<App />);
    await screen.findByRole('link', { name: /GitHub/ });
    act(() => FakeSocket.last.onopen?.());
    expect(screen.getByText('Live')).toBeInTheDocument();

    push(check(1, 'GitHub', null));
    expect(screen.getByRole('heading', { level: 1 })).toHaveTextContent('GitHub is down');
    expect(screen.getByText(/GitHub did not reply/)).toBeInTheDocument();
    push(check(1, 'GitHub', 80, '2026-12-23T20:01:00Z'));
    expect(screen.getByRole('heading', { level: 1 })).toHaveTextContent('All 2 services are up');
    expect(fetchServices).toHaveBeenCalledTimes(1);
  });

  it('reconnects and reloads after the connection drops', async () => {
    render(<App />);
    await screen.findByRole('link', { name: /GitHub/ });
    vi.useFakeTimers();
    const first = FakeSocket.last;
    act(() => first.onclose?.());
    expect(screen.getByText('Reconnecting')).toBeInTheDocument();
    await act(() => vi.advanceTimersByTimeAsync(RECONNECT_DELAY));
    expect(FakeSocket.last).not.toBe(first);
    expect(fetchServices).toHaveBeenCalledTimes(2);
  });

  it('explains when the API is unreachable, and can retry', async () => {
    vi.mocked(fetchServices).mockRejectedValueOnce(new Error('The API answered with HTTP 503'));
    render(<App />);
    expect(await screen.findByRole('alert')).toHaveTextContent('HTTP 503');
    act(() => screen.getByRole('button', { name: /try again/i }).click());
    expect(await screen.findByRole('link', { name: /GitHub/ })).toBeInTheDocument();
  });
});

describe('scope geometry', () => {
  it('puts slower services further out, and never past the rim', () => {
    expect(distance(50)).toBeLessThan(distance(500));
    expect(distance(5000)).toBe(RIM);
    expect(distance(99999)).toBe(RIM);
    expect(distance(0)).toBeGreaterThan(0);
  });

  it('spreads services evenly around the scope', () => {
    expect(bearing(1, 18) - bearing(0, 18)).toBeCloseTo(20);
  });

  it('starts a cycle at its first check, not at the previous cycle', () => {
    const at = (s: string) => `2026-12-23T20:${s}Z`;
    const checks = [check(1, 'a', 1, at('01:03')), check(2, 'b', 1, at('01:00')), check(3, 'c', 1, at('00:00'))];
    expect(latestCycle(checks)).toBe(Date.parse(at('01:00')));
    expect(latestCycle([])).toBe(0);
  });
});

describe('alerts', () => {
  const subscription = { endpoint: 'https://fcm.googleapis.com/x', unsubscribe: vi.fn().mockResolvedValue(true) };
  let subscribed: typeof subscription | null;
  const api = vi.fn();

  beforeEach(() => {
    vi.mocked(fetchServices).mockReset().mockResolvedValue([check(1, 'GitHub', 120)]);
    subscribed = null;
    subscription.unsubscribe.mockClear();
    api.mockReset().mockResolvedValue({ ok: true, json: async () => ({ key: 'BA_-' }) });
    const pushManager = { getSubscription: async () => subscribed, subscribe: async () => (subscribed = subscription) };
    Object.defineProperty(navigator, 'serviceWorker', { configurable: true, value: { ready: Promise.resolve({ pushManager }) } });
    vi.stubGlobal('PushManager', class {});
    vi.stubGlobal('Notification', { requestPermission: async () => 'granted' });
    vi.stubGlobal('fetch', api);
  });
  afterEach(() => {
    Reflect.deleteProperty(navigator, 'serviceWorker');
    vi.unstubAllGlobals();
    vi.stubGlobal('WebSocket', FakeSocket);
  });
  const turnOn = async () => {
    const button = await screen.findByRole('button', { name: /alert me/i });
    await act(async () => button.click());
  };

  it('saves the subscription, and removes it again', async () => {
    render(<App />);
    await turnOn();
    const off = await screen.findByRole('button', { name: /turn alerts off/i });
    expect(api).toHaveBeenLastCalledWith(expect.stringContaining('/api/push'), expect.objectContaining({ method: 'POST', body: JSON.stringify({ endpoint: subscription.endpoint }) }));
    await act(async () => off.click());
    await screen.findByRole('button', { name: /alert me/i });
    expect(api).toHaveBeenLastCalledWith(expect.anything(), expect.objectContaining({ method: 'DELETE' }));
  });

  it('does not claim alerts are on when the server refuses', async () => {
    api.mockResolvedValueOnce({ json: async () => ({ key: 'BA_-' }) }).mockResolvedValueOnce({ ok: false });
    render(<App />);
    await turnOn();
    expect(await screen.findByText(/could not be turned on/i)).toBeInTheDocument();
    expect(subscription.unsubscribe).toHaveBeenCalled();
    expect(screen.getByRole('button', { name: /alert me/i })).toBeEnabled();
  });
});
