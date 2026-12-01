# Angular 22.3.0 migration notes

## Status

The workspace was already on Angular **22.3.0** before this pass. No dependency bump or
configuration migration was required: the installed packages, `angular.json`, the
`tsconfig*.json` files and the `@angular/build` application builder were already at the
target version and build cleanly. The work below is therefore an audit, one legacy API
fix, and verification.

Verified versions: `@angular/core` 22.3.0, `@angular/cli` 22.3.0, TypeScript 6.0.3,
Node 26.13.1, pnpm 12.23.0.

## Change list

| File | Change |
| --- | --- |
| `src/app/layout/blank-layout.ts` | Replaced `RouterModule` with the standalone `RouterOutlet` directive in `imports`. |

No other tracked file was modified. `package.json`, `angular.json`, `tsconfig.json`,
`tsconfig.app.json` and `tsconfig.spec.json` were inspected and left unchanged because
they already match the v22 requirements.

## Audit results by migration area

### Dependencies and configuration

- All `@angular/*` runtime and dev dependencies use `^22.3.0`; `@angular/build:application`
  and `@angular/build:unit-test` (Vitest) are the current builders.
- `provideRouter`, `provideHttpClient(withInterceptors(...))`,
  `provideClientHydration(withEventReplay(), withI18nSupport())` and
  `provideBrowserGlobalErrorListeners()` are already the functional APIs.
- `bootstrapApplication` is used in both `src/main.ts` and `src/main.server.ts`.
- No `HttpClientModule`, `FormsModule`, `ReactiveFormsModule`, `BrowserModule` or
  `RouterModule` remains in application configuration after this pass.

### Deprecated APIs

- No `@NgModule`, `declarations`, `CommonModule`, or `NgIf`/`NgFor`/`NgSwitch` imports.
- No `@Input`, `@Output`, `@HostBinding`, `@HostListener`, `@ViewChild`, `@ContentChild`,
  `@Inject`, `@Optional`, `@SkipSelf` or `@Self` decorators; the code uses `input()`,
  `output()`, `viewChild()` and `inject()`.
- No explicit `ChangeDetectionStrategy.OnPush` or `ChangeDetectorRef` — v22 defaults to
  fine-grained change detection.
- No constructor injection; the remaining parameterless constructors only register
  `effect()` / `afterNextRender()` and cleanup.
- `TestBed.configureTestingModule` remains in five specs, but only with standalone
  `imports`/`providers`, which is the supported pattern.

### Standalone components and signals

- All 30 components are standalone by default (no `standalone: true` flag).
- Reactive state uses `signal`, `computed` and `httpResource`; child-to-parent
  communication uses `output()`; subscriptions are cleaned up with
  `takeUntilDestroyed()` or explicitly tracked `Subscription`s.

### Control flow

- All templates use `@if`, `@for`, `@switch`, `@empty` and `@boundary`. There are zero
  `*ngIf`, `*ngFor` or `*ngSwitch` usages in `src/**/*.html`.

### Performance and code quality

- All four feature routes are lazy-loaded with `loadChildren`, and every feature page
  uses `loadComponent`. Only the small shared layout shell and root component are eager.
- Production build reports a 1.25 MB raw initial bundle (211.81 kB estimated transfer),
  which is within the configured 1.5 MB error budget and at the 1.25 MB warning threshold.
- No deprecated RxJS path imports, `toPromise`, `Subject`-based application state, or
  unsubscribed Observables in application code.

## Verification

| Check | Result |
| --- | --- |
| `pnpm build` (production + SSR) | passed |
| `pnpm build:localized` (zh-Hans + en-US) | passed, `i18nMissingTranslation: error` satisfied |
| `pnpm test` | 8 files, 34 tests passed |
| `angular-cli` dev server on port 4200 | build succeeded, no errors |
| Browser `http://localhost:4200/` | redirected to `/passport/login`, Chinese UI rendered, no console errors |
| IDE diagnostics on changed file | 0 |
| `git status --short` | only `src/app/layout/blank-layout.ts` plus this document |

## Known follow-ups (not part of this migration)

- **i18n coverage.** Roughly 92 lines of external templates and around 30 TypeScript
  constants still contain unmarked English user-facing copy. Only `login.html` carries
  i18n markers today. Per `docs/i18n.md` and the repository rule, a full translation pass
  is a separate, explicitly requested task; it was not performed here.
- **Unused layout.** `BlankLayout` is exported from `src/app/layout/index.ts` but not
  referenced by any route. It is retained to avoid removing a potentially intended
  public layout; delete the file and its barrel export if it is confirmed dead.
- **Test noise.** `login.spec.ts` logs `Failed to initialize Tabler toast: tabler is not
  defined` on stderr because the Tabler browser global is absent in jsdom. The tests
  still pass; a test setup stub would silence it.
- **Template `any` casts.** `transfer.ts` uses `$any($event.target)` in four places;
  typed event handlers would remove them but are not required for v22 compatibility.
