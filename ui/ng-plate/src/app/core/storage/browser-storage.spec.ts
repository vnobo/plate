import { TestBed } from '@angular/core/testing';

import { BrowserStorage } from './browser-storage';
import { SessionStorage } from './session-storage';

function denyStorage(storage: Storage): void {
  vi.spyOn(storage, 'setItem').mockImplementation(() => {
    throw new DOMException('denied', 'SecurityError');
  });
  vi.spyOn(storage, 'getItem').mockImplementation(() => {
    throw new DOMException('denied', 'SecurityError');
  });
}

function expectFallback(instance: { setItem(k: string, v: string): void; getItem(k: string): string | null; removeItem(k: string): void }): void {
  expect(() => instance.setItem('k', 'v')).not.toThrow();
  expect(instance.getItem('k')).toBe('v');
  expect(() => instance.removeItem('k')).not.toThrow();
  expect(instance.getItem('k')).toBeNull();
}

describe('storage fallback', () => {
  it('browser storage survives denied access', () => {
    denyStorage(localStorage);
    expectFallback(TestBed.inject(BrowserStorage));
    vi.restoreAllMocks();
  });

  it('session storage survives denied access', () => {
    denyStorage(sessionStorage);
    expectFallback(TestBed.inject(SessionStorage));
    vi.restoreAllMocks();
  });
});
