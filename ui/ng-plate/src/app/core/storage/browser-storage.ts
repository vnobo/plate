import { isPlatformBrowser } from '@angular/common';
import { inject, Service, PLATFORM_ID } from '@angular/core';

@Service()
export class BrowserStorage {
  private readonly _platformId = inject(PLATFORM_ID);
  private readonly isBrowser = isPlatformBrowser(this._platformId);
  private readonly fallback = new Map<string, string>();

  setItem(key: string, value: string): void {
    if (!this.isBrowser) return;
    try {
      localStorage.setItem(key, value);
    } catch {
      this.fallback.set(key, value);
    }
  }

  getItem(key: string): string | null {
    if (!this.isBrowser) return null;
    try {
      return localStorage.getItem(key) ?? this.fallback.get(key) ?? null;
    } catch {
      return this.fallback.get(key) ?? null;
    }
  }

  removeItem(key: string): void {
    this.fallback.delete(key);
    if (!this.isBrowser) return;
    try {
      localStorage.removeItem(key);
    } catch {
      // The in-memory copy is already gone; keep the session consistent.
    }
  }

  clear(): void {
    this.fallback.clear();
    if (!this.isBrowser) return;
    try {
      localStorage.clear();
    } catch {
      // The in-memory copy is already gone; keep the session consistent.
    }
  }
}
