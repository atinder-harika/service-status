import '@testing-library/jest-dom';
import { vi } from 'vitest';

/** Stands in for the browser's WebSocket. Tests open it and send messages by hand. */
export class FakeSocket {
  static last: FakeSocket;
  onopen?: () => void;
  onmessage?: (event: { data: string }) => void;
  onclose?: (() => void) | null;
  constructor() {
    FakeSocket.last = this;
  }
  close() {}
}
vi.stubGlobal('WebSocket', FakeSocket);
