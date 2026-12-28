import {isPlatformBrowser} from '@angular/common';
import {afterNextRender, inject, PLATFORM_ID, Service, signal} from '@angular/core';

export interface PlateTheme {
  id: string;
  name: string;
  description: string;
  swatch: string;
}

const SPRING: PlateTheme = {
  id: 'spring',
  name: $localize`:@@settings.theme.springName:春`,
  description: $localize`:@@settings.theme.springDescription:春 · 晨雾中的新生`,
  swatch: 'var(--plate-swatch-spring)',
};

export const PLATE_THEMES: ReadonlyArray<PlateTheme> = [
  SPRING,
  {
    id: 'summer',
    name: $localize`:@@settings.theme.summerName:夏`,
    description: $localize`:@@settings.theme.summerDescription:夏 · 晴空与海风`,
    swatch: 'var(--plate-swatch-summer)',
  },
  {
    id: 'autumn',
    name: $localize`:@@settings.theme.autumnName:秋`,
    description: $localize`:@@settings.theme.autumnDescription:秋 · 黄昏的丰收`,
    swatch: 'var(--plate-swatch-autumn)',
  },
  {
    id: 'winter',
    name: $localize`:@@settings.theme.winterName:冬`,
    description: $localize`:@@settings.theme.winterDescription:冬 · 落雪与静谧山峰`,
    swatch: 'var(--plate-swatch-winter)',
  },
];

const STORAGE_KEY = 'theme';

/** Storage can throw in private mode or when cookies are blocked. The inline
    bootstrap script guards the same access; the service must not break the
    theme dropdown when a user clicks it under the same conditions. */
function readStoredSeason(): string | null {
  try {
    return localStorage.getItem(STORAGE_KEY);
  } catch {
    return null;
  }
}

function writeStoredSeason(id: string): void {
  try {
    localStorage.setItem(STORAGE_KEY, id);
  } catch {
    // Keep the DOM attribute and the signal authoritative for this session.
  }
}

@Service()
export class SettingsService {
  /** The active season id (spring / summer / autumn / winter). */
  readonly palette = signal<string>(SPRING.id);

  constructor() {
    // index.html has already applied the stored season before first paint.
    // Seed the signal from that attribute on the browser so the first Angular
    // render (login art, switcher label) already matches the painted skin;
    // reading it here, instead of in afterNextRender, also keeps SSR safe.
    if (isPlatformBrowser(inject(PLATFORM_ID))) {
      const applied = document.documentElement.getAttribute('data-season');
      if (PLATE_THEMES.some((item) => item.id === applied)) {
        this.palette.set(applied!);
      }
    }

    // Still reconcile from storage: covers a blocked inline script (e.g. CSP).
    afterNextRender(() => {
      const saved = readStoredSeason();
      const season = PLATE_THEMES.some((item) => item.id === saved) ? saved! : SPRING.id;
      this.setPalette(season);
    });
  }

  /** Selects the season: updates the data-season attribute, storage and signal.
      There is no separate light/dark axis — each season is a complete skin. */
  setPalette(id: string): void {
    const theme = PLATE_THEMES.find((item) => item.id === id) ?? SPRING;
    this.palette.set(theme.id);
    if (typeof document === 'undefined') {
      return;
    }
    document.documentElement.setAttribute('data-season', theme.id);
    writeStoredSeason(theme.id);
    this.syncBrowserChrome();
  }

  /** Keep the browser theme-color in step with the active season's body background. */
  private syncBrowserChrome(): void {
    const bodyBg = getComputedStyle(document.documentElement)
      .getPropertyValue('--tblr-body-bg')
      .trim();
    const meta = document.querySelector<HTMLMetaElement>('meta[name="theme-color"]');
    if (bodyBg && meta) {
      meta.content = bodyBg;
    }
  }
}
