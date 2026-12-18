# Spring Boot Security Practice Application

A backend-only practice project: stateless JWT authentication, three-tier authorization
(User < Admin < Superadmin), admin-approved registration, and a shared "button" scoring game whose
presses are atomic in Redis. Spring Boot 4.2, Spring Security, PostgreSQL, Redis, Flyway, springdoc.

## Run it

Requirements: JDK 25, Docker (Testcontainers also needs a running Docker daemon).

```bash
cp .env.example .env        # then fill in the four required values
./build.sh                  # tests + 90% coverage gate -> package -> image -> `docker compose up`
```

Then open Swagger UI at <http://localhost:8080/swagger-ui.html> (OpenAPI JSON at `/v3/api-docs`; both are public).
Log in as the Superadmin you configured in `.env` via `POST /api/v1/auth/login`.

| Variable | Purpose |
| --- | --- |
| `JWT_SECRET` | HS256 signing key, at least 32 bytes (`openssl rand -base64 48`) |
| `DB_PASSWORD` | PostgreSQL password |
| `SUPERADMIN_USERNAME`, `SUPERADMIN_PASSWORD` | First Superadmin, seeded when none exists (app refuses to start otherwise) |
| `REDIS_MAXMEMORY` | Optional, default `128mb` |
| `CACHE_FLUSH_INTERVAL`, `CACHE_ENTRY_TTL` | Optional, defaults `10s` and `1h` |

Useful commands:

```bash
./mvnw test                          # unit tests only (*Test)
./mvnw verify                        # also Testcontainers integration tests (*IT), JaCoCo report
                                     # (target/site/jacoco) and the 90% line gate
./mvnw verify -Dcoverage.minimum=0   # run without the gate while diagnosing failures
```

## How it works

**Tokens.** A JWT carries only the account id and a `tokenVersion`; role and status are read from PostgreSQL on
every request in a single indexed read that also checks the token version, so a superseded token is rejected
immediately. Inside the final 5 minutes a renewal does
`UPDATE ... SET token_version = token_version + 1 WHERE id = ? AND token_version = ?`, so exactly one of many
concurrent requests wins; the rest get 401. The fresh token comes back
in `X-Renewed-Token`, even on error responses. Password changes and resets bump the version the same way.

**The button.** One Lua script in Redis checks the user's cooldown, reads the button, adds the points, re-rolls the
button and starts the cooldown. The random source is the `PerfectRoller` bean, replaced in tests.

**Redis vs PostgreSQL.** Redis holds `score`, `last_press`, `last_active` and the button state.
A flusher writes changes to PostgreSQL every 10 seconds (and on shutdown). Entries with unflushed changes carry no
TTL, so the `volatile-lru` eviction policy can only evict clean entries; a miss reloads from PostgreSQL.
The leaderboard and `GET /users` are served from PostgreSQL, so they can lag by up to one flush interval.

**Last-Superadmin rule.** `POST /me/demote` locks all active Superadmin rows (`SELECT ... FOR UPDATE`, in id
order) and counts the others inside one transaction, so simultaneous self-demotions cannot leave zero Superadmins.

**Maintenance mode.** A Superadmin can switch the API into maintenance mode with
`PUT /api/v1/admin/maintenance` and body `{"enabled": true}` (`GET` shows the current state; both return
`{"enabled": bool}`, are Superadmin-only and toggles are audit-logged). While it is on, `MaintenanceFilter` answers every
`/api/v1/**` request with a 503 Problem Details response and `Retry-After`, except `POST /api/v1/auth/login` and
requests from an active Superadmin, so they can keep working and switch it off. Swagger UI, `/v3/api-docs` and
`/error` are unaffected. The filter is added with `addFilterAfter(..., JwtAuthFilter.class)` so it can read the
`SecurityContext`, and it runs before authorization, so during maintenance even an anonymous or under-privileged
request gets 503 rather than 401/403. It is created with `new` inside `SecurityConfig`, not declared as a bean:
Spring Boot registers every `Filter` bean with the servlet container as well, which would run it twice and outside
Spring Security. The flag is an in-memory `AtomicBoolean`, so it is per instance and resets on restart; several
instances would need it in shared storage.

## Design decisions

Behaviour the requirements left open:

- `GET /users` takes an optional `status` (`ACTIVE` default, or `FROZEN`). Without it an Admin could never find a
  frozen account to unfreeze, because the PRD excludes frozen accounts from the list.
- Frozen accounts are never renewed and get 403 (not 401) with a still-valid token. Frozen accounts cannot log in.
- Authentication, renewal and password changes and resets use PostgreSQL only, so they keep working when Redis is down.
- `PUT /me/password` returns 204 and invalidates every token; log in again.
- Roles are changed one tier at a time (`USER -> ADMIN -> SUPERADMIN`); skipping a tier is a 400.
- Enum values in JSON are upper case (`"ADMIN"`, `"ACTIVE"`).
- Login on a bad password, unknown user or frozen account all return the same 401 message.
- Username/password validation messages are checked in this order: invalid characters, spacing, length.
- `GET /registrations` accepts `page`/`size` like the other lists (the PRD does not paginate it).
- A press that is rejected for cooldown still consumes one call of the random source (the roll happens before the
  atomic script), but never changes the button.

## Toolchain notes

- `mvnw` is a small hand-written wrapper; regenerate the official one with `mvn wrapper:wrapper` if you prefer.
- The Redis-outage integration test pauses the Redis container through the Docker API, so Docker must be running
  for `./mvnw verify`.
