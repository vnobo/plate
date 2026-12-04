# AGENTS.md — Backend (boot/)

This is the nearest guide for backend (Java) work under `boot/` — read it alongside the root [
`AGENTS.md`](../AGENTS.md). **Division of responsibility** (kept deliberately non-overlapping to avoid drift):

- **Root `AGENTS.md`**: shared/authoritative rules — §0 coding standards (Java + TypeScript), §1 dev commands,
  §3 architecture, §5 dependency rules, §6 data model, §7 API contract, §11 security, §12 commit/PR.
- **This file**: backend-only detail — Gradle module layout, package structure, entity/SQL/cache/security specifics,
  and backend-only additions to the coding standards.

`AGENTS.md` is the cross-agent source of truth (no root/backend `CLAUDE.md` exists). Where the two files overlap,
the root file wins for shared rules; this file only adds backend-specific information.

## Project Overview

Single Gradle multi-module build: root project `plate` with one submodule `platform`. Group ID `com.alex.plate`, version
`4.2.0`. Spring Boot 4.2.0 / WebFlux / R2DBC / Redis, Java 25 with virtual threads.

## Common Commands

All commands run from `boot/` directory:

```bash
./gradlew build                    # Full build with tests
./gradlew :platform:build          # Platform module only
./gradlew :platform:compileJava    # Compile only, skip tests
./gradlew :platform:bootRun --args='--spring.profiles.active=local'  # Run locally (port 8080)
./gradlew test                     # All tests (requires Docker for Testcontainers)
./gradlew :platform:test           # Platform tests only
./gradlew :platform:test --tests "com.plate.boot.security.SecurityManagerTest"  # Single class
./gradlew :platform:test --tests "*MethodName*"  # Single method
./gradlew bootBuildImage           # Build OCI image via Buildpacks
./gradlew nativeCompile            # GraalVM native image
```

## Architecture

### Tech Stack

- **Framework**: Spring Boot 4.2.0, Spring WebFlux (reactive, non-blocking on Netty)
- **Database**: PostgreSQL via R2DBC (reactive), Flyway migrations (V1.0.0–V1.0.5)
- **Cache/Session**: Redis (cache prefix `plate:caches:`, 10min TTL; session 8h timeout)
- **Security**: Spring Security (session-based, `@PreAuthorize`), GitHub OAuth2, CSRF cookie tokens
- **Java**: 25 with virtual threads (`spring.threads.virtual.enabled: true`)
- **Logging**: Log4j2 (Logback excluded), `@Log4j2` annotation
- **JSON**: Jackson 3.x (`tools.jackson.databind`), use `ContextUtils.OBJECT_MAPPER` — never `new ObjectMapper()`
- **UUIDs**: UUIDv7 via local `Uuid7` generator (RFC 9562, no third-party dependency), use `ContextUtils.nextId()`

### Package Structure

```
com.plate.boot/
├── config/            # WebConfiguration, R2dbcConfiguration, RedisConfiguration, SessionConfiguration
├── commons/           # OPEN shared kernel; never imports security/relational
│   ├── base/          # AbstractEntity<T>, AbstractEvent, BaseEntity<T>, BaseView,
│   │                  # UserAuditor, AuthenticatedUser, AuditorProvider, HttpHeadersConstants
│   ├── query/         # QueryFragment (fluent SQL builder), QueryHelper, QueryJsonHelper
│   ├── utils/         # ContextUtils (global helpers), DatabaseUtils, BeanUtils
│   ├── converters/    # R2DBC type converters (JsonNode, UserAuditor, CustomTypes)
│   └── exception/     # RestServerException, QueryException, JsonException, JsonPointerException
├── relational/        # Business data: dictionaries/, logger/, menus/ (menus = @NamedInterface)
│   └── LoggerFilter   # WebFilter for audit logging on non-safe HTTP methods
└── security/          # Auth domain: SecurityManager, SecurityConfiguration, captcha/, oauth2/,
                       # core/ (user/, group/, tenant/)
```

Spring Modulith 2.2.0 modules are declared in `package-info.java`; the arrangement is enforced by
`ModulithArchitectureTests` (`ApplicationModules.verify()`). See root `AGENTS.md` §5 for the
`allowedDependencies` contract. Keep `SecurityConfiguration` in the security module and shared
contracts in commons — never reintroduce a `commons → security` import.

### Request Pipeline

1. Netty (HTTP/2, port 8080) → `LoggerFilter` (audit logging for non-safe methods)
2. Spring Security: session from Redis-backed WebSession, CSRF cookie validation, `@PreAuthorize`
3. `WebConfiguration` routes by path prefix: `/rel/**` → `com.plate.boot.relational`, `/sec/**` → `com.plate.boot.security` (prefixes defined in `application.yml` `spring.webflux.properties.path-prefixes`, no `/v1` in the path; API version goes via `x-api-version` header)
4. Controller → Service (Spring Cache annotations, Redis caching, event publishing) → Repository (R2DBC `ReactiveCrudRepository` or `DatabaseClient`)

### Entity Pattern

- All entities extend `AbstractEntity<T>` implementing `BaseEntity<T>`
- Fields: `id`, `code` (UUIDv7, auto-generated), `tenantCode`, `extend` (JsonNode/JSONB), `version`, `createdBy/At`, `updatedBy/At`
- Transient fields: `query` (Map for dynamic queries), `search` (full-text), `securityCode` (current user UUID)
- `BaseEntity.query()` builds `QueryFragment` from entity fields for dynamic queries

### Dynamic SQL (QueryFragment)

- Extends `HashMap<String, Object>` — fluent parameterized SQL builder
- Methods: `from()`, `column()`, `where()`, `in()`, `like()`, `between()`, `orderBy()`, `groupBy()`, `limit()`, `pageable()`, `ts()` (PostgreSQL tsvector)
- `querySql()` → SELECT, `countSql()` → COUNT
- `QueryHelper` converts entities to Spring Data `Criteria`
- `QueryJsonHelper` parses HTTP params like `extend.fieldNameEq=value` into JSONB conditions

### Caching

- Services use Spring Cache annotations (`@Cacheable`, `@CacheEvict`, `@CacheConfig`) over the Redis cache manager; there is no `AbstractCache` base class anymore
- Redis prefix `plate:caches:`, TTL 10min (5min in tests)

### Security

- Auth: Form login, HTTP Basic, GitHub OAuth2
- Session: Redis-backed WebSession, one concurrent session per principal
- Roles: `ROLE_SYSTEM_ADMINISTRATORS`, `ROLE_USER` (fixed, via `@PreAuthorize`)
- Multi-tenancy: every table has `tenant_code`, filtered via `SecurityDetails.getTenantCode()`
- CSRF: cookie-based, excluded for safe methods and `/oauth2/none` POST

### Database

All tables prefixed `se_`: `se_users`, `se_authorities`, `se_groups`, `se_group_authorities`, `se_group_members`, `se_tenants`, `se_tenant_members`, `se_menus`, `se_loggers`, `se_dictionaries`.

Common columns: UUIDv7 `code` (PK), `tenant_code`, `extend` JSONB, `text_search` tsvector (GIN-indexed, zhparser for Chinese), auto-updating `updated_at` triggers.

## Key Conventions

- Use `ContextUtils.OBJECT_MAPPER` for JSON — never `new ObjectMapper()`
- Use `ContextUtils.nextId()` for entity UUIDs (time-ordered UUIDv7)
- Use `ContextUtils.securityDetails()` for reactive current-user lookup (not `SecurityContextHolder`)
- Use `ContextUtils.eventPublisher(event)` to fire `ApplicationEvent` for decoupled audit logging
- Use `@RequiredArgsConstructor` with `final` fields for dependency injection (Lombok)
- Use `@Log4j2` for logging — Logback is excluded
- Response DTOs (e.g., `UserRes`) must omit sensitive fields like passwords
- Path prefixes: `/rel` for relational, `/sec` for security endpoints (config-driven via `WebfluxProperties`; no `/v1` path segment)
- Use `QueryFragment`/`QueryHelper`/`QueryJsonHelper` for all dynamic SQL — never string concatenation
- Client-visible failures throw `RestServerException.withStatus(HttpStatus.CONFLICT|NOT_FOUND|BAD_REQUEST, …)`;
  `withMsg(...)` is the 500 default for genuine server errors. Never reintroduce a 500 for a validation/conflict path.

## Coding Standards (MANDATORY)

All Java in this backend MUST follow the **authoritative Java standards in root [`AGENTS.md` §0](../AGENTS.md)** —
Alibaba Java Coding Guidelines plus WebFlux reactive discipline (naming, OOP, 4-space formatting, collections/maps,
reactive chaining, exceptions/logging, Javadoc). The full rules live in **§0 only**; do not duplicate them here, so
there is a single maintenance source. They are enforced by agent discipline only — there is intentionally **no
ESLint/PMD/Checkstyle/JaCoCo config, no `lint`/`coverage` script, and no CI quality gate**; do not add them.

**Backend-only additions** (on top of root §0):

- **Virtual threads**: with Java 25 virtual threads enabled, still do not share mutable state across requests via
  `synchronized` — prefer `java.util.concurrent` utilities. Never `Executors.newFixedThreadPool`/`newCachedThreadPool`;
  use `ThreadPoolExecutor` with a bounded queue.
- **DI / logging**: use `@RequiredArgsConstructor` with `final` fields (Lombok) and `@Log4j2` (Logback excluded);
  see Key Conventions above.
- **JSON / IDs**: use `ContextUtils.OBJECT_MAPPER` (never `new ObjectMapper()`) and `ContextUtils.nextId()` (UUIDv7).

## Testing

Tests use **Testcontainers** with real PostgreSQL (`ghcr.io/vnobo/postgres` image with zhparser) and Redis containers — no mocking of database/cache. Test config: `platform/src/test/resources/application.yml`. Docker daemon must be running.

Test frameworks: JUnit 5, `StepVerifier` (reactive), `WebTestClient` (WebFlux), Mockito.

Architecture tests (`ModulithArchitectureTests`) run with the normal suite and fail the build on
module cycles, internal-package access or undeclared dependencies. Generate PlantUML module diagrams
on demand with `./gradlew :platform:test --tests "com.plate.boot.ModulithDocumentationTests"`
(output in `platform/build/spring-modulith-docs/`). Do NOT use `@ApplicationModuleTest`: AOT test
processing fails with the current GraalVM/Jackson 3 setup.

## Environment

- Java 25+, Gradle 9.9.2 (wrapper included)
- PostgreSQL 17+ (with `uuid-ossp`, `pg_trgm`, `zhparser` extensions)
- Redis 7.0+
- Local profile connects to `127.0.0.1:5432/plate` (PostgreSQL, user `farmer`, password `123456`) and `127.0.0.1` (Redis)
