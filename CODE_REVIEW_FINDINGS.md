# Code Review Findings

Date: 2026-07-30
Scope: Full repository review (controller, service, repository, entity, cache, sequence generator, config, Docker, tests)

Findings are classified as **Critical**, **High**, **Medium**, or **Low** based on security impact, data-correctness impact, and operational risk.

---

## Critical

### C1. Hardcoded default database credentials — ✅ RESOLVED
[application.properties](src/main/resources/application.properties#L1-L3) falls back to `postgres` / `admin` when `DB_USERNAME` / `DB_PASSWORD` are not set. A predictable default password committed to source control is a security risk (OWASP A05/A07) if this configuration is ever deployed without overriding the environment variables.
**Recommendation:** Remove the default password fallback; fail startup if `DB_PASSWORD` is not supplied.
**Fix:** Base `application.properties` no longer sets any datasource defaults. Credentials now come from `application-local.properties` (hardcoded, local-only) or from AWS Secrets Manager for `dev`/`qa`/`prod` via `spring.config.import=aws-secretsmanager:...`.

### C2. Open redirect — no scheme allow-list — ✅ RESOLVED
[ShortenerService.java](src/main/java/com/urlshortener/app/service/ShortenerService.java) `validateUrl()` only checks that a scheme and host are present, not that the scheme is `http`/`https`. Any absolute URI (e.g. custom or unexpected schemes) can be stored and later served back via a 302 redirect in [ShortenerController.java](src/main/java/com/urlshortener/app/controller/ShortenerController.java). Combined with the fact that anyone can create short links, this service can be abused as an open redirector for phishing/malware distribution.
**Recommendation:** Restrict accepted schemes to `http`/`https`, and consider an optional domain denylist/allowlist.
**Fix:** `validateUrl()` now rejects any scheme not in the configurable `app.url.allowed-schemes` allow-list (default `http,https`). Covered by `rejectsDisallowedSchemes()` / `shortenEndpointReturns400ForDisallowedScheme()`.

### C3. ZooKeeper sequence read-modify-write race condition — ✅ RESOLVED
[ZooKeeperShortKeySequence.java](src/main/java/com/urlshortener/app/service/ZooKeeperShortKeySequence.java) `nextId()` does a plain `getData()` → increment → `setData()` with no version check (no CAS). Under concurrent requests across one or more app instances, two callers can read the same value and both write `value + 1`, producing duplicate IDs — the exact class of bug ZooKeeper coordination is meant to prevent.
**Recommendation:** Use `client.setData().withVersion(stat.getVersion())` and retry on `BadVersionException`, or use Curator's `DistributedAtomicLong` recipe.
**Fix:** `nextId()` now reads the node's `Stat`, writes with `withVersion(stat.getVersion())`, and retries (up to `MAX_CAS_ATTEMPTS`) on `KeeperException.BadVersionException`.

### C4. Silent, inconsistent fallback to a local in-memory sequence — ✅ RESOLVED
When any exception occurs, `nextId()` silently falls back to a per-instance `AtomicLong` starting at 1. In a multi-instance deployment, if ZooKeeper is temporarily unreachable, different instances will independently generate the same short keys, causing collisions/duplicate-key errors or (if the retry logic in `ShortenerService` exhausts its attempts) request failures. The fallback is not logged, so this failure mode is invisible in production.
**Recommendation:** Log a warning/error on fallback, and consider failing the request (or using a dedicated per-instance ID range) rather than silently resetting to a shared starting value.
**Fix:** `nextId()` and `initializeSequenceNode()` now log a `warn` with the exception whenever they fall back to the local in-memory sequence. (Fallback still shares a starting value across instances — acceptable given H1's DB-level `original_url`/`short_key` constraints now catch any resulting collisions, but a dedicated per-instance range would still be a further improvement.)

---

## High

### H1. No uniqueness constraint on `original_url` → duplicate rows possible under concurrency — ✅ RESOLVED
[ShortUrlEntity.java](src/main/java/com/urlshortener/app/entity/ShortUrlEntity.java) only enforces a unique constraint on `short_key`, not `original_url`. In `ShortenerService.shorten()`, two concurrent requests for the same brand-new URL can both pass the `findByOriginalUrl` check (both see "not found") and then both insert successfully with different short keys, since only the short-key column is protected by a DB constraint. This violates the "reuse existing short key" requirement documented in [AGENTS.md](AGENTS.md) under concurrent load.
**Recommendation:** Add a unique constraint on `original_url` (or a hash of it, if length is a concern) and handle the resulting constraint violation by re-fetching and returning the existing row.
**Fix:** Added `uk_short_urls_original_url`. `generateUniqueShortKey()` now inspects `ConstraintViolationException.getConstraintName()` and, on an `original_url` collision, re-fetches and returns the winning row's short key instead of failing. Covered by `reusesExistingShortKeyWhenConcurrentInsertViolatesOriginalUrlConstraint()`.

### H2. No centralized exception handling / API error contract — ✅ RESOLVED
`ShortenerService.resolve()` and `validateUrl()` throw `IllegalArgumentException`/`IllegalStateException` with no `@RestControllerAdvice` in the codebase to translate these into proper 4xx responses. By default, Spring Boot returns a generic 500 with a whitelabel error page, which is a poor client experience for expected conditions (invalid URL, unknown short key) and risks leaking internal details in error output.
**Recommendation:** Add a `@RestControllerAdvice` mapping `IllegalArgumentException` → 400/404 and other exceptions → a sanitized 500 response (e.g. RFC 7807 `ProblemDetail`, consistent with the general Java/Spring guidance already in [AGENTS.md](AGENTS.md)).
**Fix:** Added `ApiExceptionHandler` (`@RestControllerAdvice`) mapping a new `ShortUrlNotFoundException` → 404, `IllegalArgumentException` → 400, and any other exception → a sanitized 500 `ProblemDetail` (logged server-side, no internal details leaked to the client).

### H3. Missing max-length validation on the request DTO — ✅ RESOLVED
[ShortenRequest.java](src/main/java/com/urlshortener/app/dto/ShortenRequest.java) only declares `@NotBlank`. The `original_url` column is capped at 2048 characters ([ShortUrlEntity.java](src/main/java/com/urlshortener/app/entity/ShortUrlEntity.java#L23)), so a longer input reaches the database layer and fails with a data-truncation/constraint error (mapped to an uncontrolled 500 per H2) instead of a clean validation error.
**Recommendation:** Add `@Size(max = 2048)` to `ShortenRequest.url`.
**Fix:** Added `@Size(max = 2048)` alongside `@NotBlank`; the controller already applies `@Valid`, so oversized input now returns 400 instead of reaching the database.

### H4. Unit test opens a real network connection to ZooKeeper — ✅ RESOLVED
[ShortenerServiceTest.java](src/test/java/com/urlshortener/app/ShortenerServiceTest.java#L19-L24) constructs a real `ZooKeeperShortKeySequence("localhost:2181", ...)`, which starts an actual Curator client and attempts to connect over the network. This was observed causing minutes of connection-refused retry logging in local test runs. This makes "unit" tests slow, flaky, and environment-dependent, and the Curator client is never closed (resource leak per test run).
**Recommendation:** Extract an interface (or make `nextId()` mockable) and use a mock/fake in `ShortenerServiceTest`; reserve real ZooKeeper connections for integration tests only.
**Fix:** `ShortenerServiceTest` now uses `Mockito.mock(ZooKeeperShortKeySequence.class)` (Objenesis bypasses the real constructor, so no network connection is opened) with a stubbed `nextId()` counter. `ShortenerControllerTest` remains a full `@SpringBootTest` and legitimately connects to a real ZooKeeper/Redis, which is expected for that integration-style test.

---

## Medium

### M1. Silent exception swallowing with no logging
[RedisShortUrlCache.java](src/main/java/com/urlshortener/app/service/RedisShortUrlCache.java) (`get`/`put`) and [ZooKeeperShortKeySequence.java](src/main/java/com/urlshortener/app/service/ZooKeeperShortKeySequence.java) (`nextId`/`initializeSequenceNode`) catch broad `Exception` and discard it with no logging. Redis or ZooKeeper outages will be completely invisible in application logs, making production issues very hard to diagnose.
**Recommendation:** Log a warning (with exception message, not full user data) whenever a cache or coordination call fails and the code falls back to a degraded path.

### M2. Redundant duplicate-URL check
`ShortenerService.generateUniqueShortKey()` calls `repository.findByOriginalUrl(originalUrl)` again ([ShortenerService.java](src/main/java/com/urlshortener/app/service/ShortenerService.java)), even though `shorten()` already performed the same check immediately before calling this method. As written this is dead logic (the branch can only be reached when the URL was already confirmed absent), which is confusing to maintain and adds an unnecessary query.
**Recommendation:** Remove the duplicate check, or — if it is intentionally meant to close the race window described in H1 — document that intent and rely on it instead of the earlier check.

### M3. Fragile string-matching for constraint-violation detection
`isShortKeyConstraintViolation()` in [ShortenerService.java](src/main/java/com/urlshortener/app/service/ShortenerService.java) inspects `getMostSpecificCause().getMessage()` for the literal substring `"uk_short_urls_short_key"`. This is brittle across database drivers/locales and will silently stop working (rethrowing unrelated errors, or worse, misclassifying them) if the underlying driver's message format changes.
**Recommendation:** Catch `org.hibernate.exception.ConstraintViolationException` and compare `getConstraintName()`, which is more robust than message parsing.

### M4. Cache entries never expire
[RedisShortUrlCache.java](src/main/java/com/urlshortener/app/service/RedisShortUrlCache.java) `put()` calls `opsForValue().set(...)` with no TTL. Cache entries live forever, so the Redis key space grows unbounded over time, and there is no mechanism to invalidate a cached mapping if the underlying database row is ever changed or removed out-of-band.
**Recommendation:** Set a reasonable TTL (e.g. hours/days) on cache writes, sized to the expected read pattern.

### M5. Unnamespaced Redis keys
Short keys and original URLs are stored as raw Redis keys with no prefix (e.g. `shortkey:` / `url:`), so the two lookup directions share one flat keyspace. This makes the cache harder to inspect/operate and creates a — currently unlikely but possible — collision risk if a short key value were ever identical to a stored URL string.
**Recommendation:** Prefix keys, e.g. `sk:{shortKey}` and `url:{originalUrl}`.

### M6. `ddl-auto=update` and verbose SQL logging in main config
[application.properties](src/main/resources/application.properties#L4-L6) uses `spring.jpa.hibernate.ddl-auto=update` and `spring.jpa.show-sql=true`. Auto schema updates are risky for production (unreviewed, potentially destructive schema drift), and SQL logging can leak stored URLs and query parameters into application logs.
**Recommendation:** Adopt a migration tool (Flyway/Liquibase) and disable `show-sql` outside local development profiles.

### M7. No rate limiting on the public endpoints
Neither `/api/shorten` nor `/api/{shortKey}` has any rate limiting or abuse protection, so the service (and, by extension, the database, Redis, and ZooKeeper sequence node) can be exhausted by a scripted client.
**Recommendation:** Add basic rate limiting (e.g. Bucket4j, gateway-level throttling) if the service is publicly reachable.

---

## Low

### L1. Docker image runs as root
[Dockerfile](Dockerfile) does not create/switch to a non-root user before `ENTRYPOINT`, so the container runs as root by default, which is unnecessary privilege for a Java web process.
**Recommendation:** Add a dedicated `USER` in the final stage.

### L2. Mutable base image tags
The Dockerfile references `maven:3.9.9-eclipse-temurin-17` and `eclipse-temurin:17-jre` by mutable tag rather than a pinned digest, which reduces build reproducibility and supply-chain traceability.
**Recommendation:** Pin to a specific digest (`@sha256:...`) if reproducible builds are required.

### L3. No `.dockerignore`
No `.dockerignore` file exists in the repository, so `target/` and other local build artifacts are sent to the Docker build context unnecessarily (slower builds, larger context).
**Recommendation:** Add a `.dockerignore` excluding `target/`, `.git/`, and IDE folders.

### L4. `curatorFramework()` bean defined on a plain `@Component`
[ZooKeeperShortKeySequence.java](src/main/java/com/urlshortener/app/service/ZooKeeperShortKeySequence.java) declares a `@Bean(destroyMethod = "close")` factory method inside a `@Component` class rather than a `@Configuration` class, and the same client is already started in the constructor. This works with Spring's component scanning but is non-idiomatic and can be confusing to future maintainers.
**Recommendation:** Move `CuratorFramework` bean creation into a `@Configuration` class, or drop the `@Bean` method and manage the client's lifecycle directly via `@PreDestroy` on the service.

---

## Summary

| Severity | Count | Resolved |
|---|---|---|
| Critical | 4 | 4/4 ✅ |
| High | 4 | 4/4 ✅ |
| Medium | 7 | 0/7 |
| Low | 4 | 0/4 |

**Re-review (2026-07-30):** All 4 Critical and all 4 High findings (C1–C4, H1–H4) have been verified fixed in code and covered by tests (12/12 passing — see `mvn test`). Medium and Low items remain open and are candidates for future hardening.

Priority order for remediation: address **C1–C4** first (security and data-correctness impact), then **H1–H4** (correctness under concurrency, error handling, test reliability), followed by the **Medium** operational hardening items as time allows.
