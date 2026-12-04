# Backend review: Spring Modulith structure and logic fixes

Scope: `boot/platform` (Spring Boot 4.2 / WebFlux / R2DBC, Java 25). Reviewed the module
declarations, the architecture test, the full test suite and the cross-module import graph,
then fixed the defects the review and the failing tests exposed. Baseline: 603 tests with
11 failures; after both review passes: 604 tests, all green (`./gradlew :platform:test`).

## Current structure

- Four modules declared in `package-info.java`: `commons` (OPEN shared kernel), `config`,
  `relational`, `security` (CLOSED).
- `relational::menus` is the only named interface; `security` consumes `MenuEvent` through
  it, everything else stays inside its module.
- `ModulithArchitectureTests` runs with the normal suite (`ApplicationModules.verify()`);
  `ModulithDocumentationTests` generates the PlantUML diagrams on demand.
- The request pipeline is unchanged: `LoggerFilter` → Spring Security → path-prefix routing →
  controller → service (`@Cacheable`/`@CacheEvict`) → repository.

## Defects fixed

| # | Defect | Evidence / impact | Fix |
|---|--------|-------------------|-----|
| 1 | Testcontainers waited for a PostgreSQL log line that the image never emits (`数据库系统准备接受连接` vs the actual `数据库系统已准备好接受连接`) | every context/integration test failed with `ContainerLaunchException` (8 failures) | corrected the wait pattern in `InfrastructureConfiguration` |
| 2 | `ContextUtils.createDelegatingPasswordEncoder` only mapped bcrypt/pbkdf2/scrypt/argon2; `noop`, `ldap`, `MD4`, `MD5`, `SHA-*`, `sha256` were missing | `encode()` with those ids threw `IllegalArgumentException` (2 failures); legacy password migration impossible | restored the full Spring Security encoder map |
| 3 | `SecurityManager.findByUsername` fired `loginSuccess(...).subscribe(...)` from `doOnSuccess`, so `login_time` update failures were swallowed and the extra `publishOn(boundedElastic)` was redundant | stale login timestamp could not be detected (1 failure); errors lost | chained the update with `flatMap`/`thenReturn` so failures propagate |
| 4 | `LoggerFilter` parsed every non-safe request body with `bodyToMono(Object.class)`; requests without a content type (DELETE, body-less POST) failed with **415 before reaching the controller** | audit filter could break real DELETE/POST endpoints | skip parsing when there is no content type; tolerate `UnsupportedMediaTypeStatusException` |
| 5 | `LoggerFilter` used `getRequiredAttribute` for a cached request body that is absent on body-less requests | audit-entry failure after the response was written | return an empty JSON object and keep the audit entry |
| 6 | `LoggerFilter.releaseResources` released only the backup buffers; the joined request/response `DataBuffer`s were never released | pooled (direct-memory) buffer leak per logged request | release cached request/response bodies once each (identity-guarded) |
| 7 | `RestServerException` extended `ServerErrorException`, so every domain failure was HTTP **500** (`User already exists`, `User not found`, invalid password change, dictionary/menu conflicts …) | wrong API contract for client errors; 5xx alerts for user mistakes | exception now extends `ResponseStatusException` and carries a status; `GlobalExceptionHandler` renders it; call sites use 409/404/400 |
| 8 | `MenusService.save` returned an empty Mono when updating a non-existent row | silent no-op with a success response | `404` when the row is missing (same as `UsersService.save`) |
| 9 | `UserAuthoritiesService.onMenuDeletedEvent` called `Set.of(null)` when a menu has no authority | NPE inside event handling | skip blank authorities; added the missing error handler |
| 10 | Several event listeners and the nightly log cleanup subscribed without an error handler (`GroupMembersService`, `LoggersService`) | failures only surfaced as Reactor "onErrorDropped" | added explicit error logging (typo `coe` fixed) |
| 11 | `QueryJsonHelper` built `extend.<column>` conditions from an unvalidated first path segment, and `Between`/`NotBetween` indexed `range[1]` blindly | SQL identifier injection risk; `ArrayIndexOutOfBoundsException` → 500 for malformed input | validate the column with the existing `[a-zA-Z0-9_]+` rule; require two bounds; raise `QueryException` with `400 Bad Request` |
| 12 | `CaptchaFilter` was not registered as a bean (lost during the security/config refactor), while `ApplicationContextTests` asserted `captchaFilter` | context test failure; intended captcha protection unwired | restored the `captchaFilter` bean in `SecurityConfiguration` |
| 13 | Integration tests sent the session token as `Authorization: Bearer`, but the API reads `X-Auth-Token` | `Dictionaries`/`Captcha` integration tests returned 401 | tests use the documented `X-Auth-Token` header |
| 14 | `commons` imported `relational.MethodType`; two converter classes registered duplicate `String ⇄ MethodType` converters with different exception semantics | shared kernel depended on a business module; ambiguous converter registration | moved `MethodType` to `commons.base`; deleted the duplicate `CustomTypesConverters` (kept the validating converter in `JsonNodeConverters`) |

## Second-pass findings (fixed)

A second review of the uncommitted fix set found four additional defects, all fixed:

| # | Defect | Evidence / impact | Fix |
|---|--------|-------------------|-----|
| 15 | `RestServerException.withStatus` declared a `@Nullable`-compatible factory but dereferenced `cause` unconditionally | `withMsg(reason, null)` threw NPE, defeating the 500 default | guard `cause` before copying message/stack trace; added a null-cause regression test |
| 16 | Every `GlobalExceptionHandler` handler passed `exchange.getRequest().getHeaders()` as response headers | request `Authorization` / `Cookie` / `Content-Type` echoed back in error responses | use `HttpHeaders.EMPTY` for all four handlers |
| 17 | `GlobalExceptionHandler` used string concatenation and passed an unformatted message as the log pattern | parameterized logging unavailable, throwable dropped when message contains `{}` | switched to `@Log4j2` `log` with `%s`-free parameterized calls |
| 18 | `QueryJsonHelper.splitRange` checked `length < 2` only | `"10,20,30"` silently used the first two bounds | require exactly two bounds; added a regression test |

## Verification

```bash
cd boot
./gradlew :platform:compileJava :platform:compileTestJava   # clean
./gradlew :platform:test                                   # 604 tests, BUILD SUCCESSFUL
```

The architecture test passes with the corrected module graph (no `commons → relational`
imports remain). Note that `ApplicationModules.verify()` did **not** flag those imports while
`commons` is declared `OPEN`: outgoing dependencies of an OPEN module are effectively outside
the check, so the documented rule still needs review discipline (or a stricter module type).

## Residual debt (reviewed, intentionally not changed)

- `commons/utils/DatabaseUtils` is a static service locator (`ENTITY_TEMPLATE`,
  `DATABASE_CLIENT`, …) and still imports `config.HttpCodecsProperties` to fill
  `MAX_IN_MEMORY_SIZE`, a field no production code reads anymore (`getBeanSize` is only used
  by tests). Removing it means touching ~9 test classes; candidate for a dedicated cleanup.
- `@Cacheable` on reactive methods caches the publisher: a cold `Mono`/`Flux` can re-execute
  on every subscriber, and `sync = true` on `LoggersService.page` deserves a cache-hit test.
- Event listeners keep the `.subscribe()` fire-and-forget pattern because no persistent event
  registry is enabled; cleanup is at-most-once and not part of the caller transaction.
- `CaptchaFilter` only matches `/oauth2/token`, which this application does not expose; the
  bean is wired but inert until such an endpoint exists.
- `R2dbcConfiguration` injects every `Converter` bean; keep converter classes free of
  duplicate type pairs (applies to future additions).
- `QueryFragment` still accepts raw SQL fragments/columns from server-side code; only the
  JSON-query entry point validates client input.
- `RuntimeException`/`DataAccessException` responses still expose the exception message in
  `ProblemDetail.detail`; consider a generic 5xx detail for production.
