# URL Shortener

A backend service that turns long URLs into short, non-guessable codes and redirects visitors to the original link. Built with Spring Boot as a learning project that goes beyond basic CRUD: ID obfuscation, caching, and resilience.

## Features

- Shorten any URL into a scrambled, non-sequential code (Hashids)
- Fast redirects with Redis cache-aside, falling back to Postgres
- Per-client rate limiting (Bucket4j)
- One-command setup with Docker Compose

## Tech Stack

- Java, Spring Boot, Maven
- Spring Data JPA + PostgreSQL
- Hashids (reversible ID obfuscation)
- Redis (cache-aside)
- Docker + Docker Compose (multi-stage build)

## API

| Method | Endpoint | Description | Success |
|---|---|---|---|
| POST | `/api/shorten` | Body: `{"url": "https://example.com/long/path"}` | `201 Created`, body: `{"shortCode": "vKpAJk"}` |
| GET | `/api/{code}` | Redirects to the original URL | `302 Found` + `Location` header |

### Error handling

| Case | Status |
|---|---|
| Short code can't be decoded (garbage or invalid characters) | `400 Bad Request` |
| Code decodes fine, but no matching row exists | `404 Not Found` |

## How it works

**Shorten**
1. The long URL is saved, and Postgres generates an auto-increment id.
2. The id is encoded with **Hashids** (salted, reversible), so sequential ids produce scrambled codes that can't be enumerated by counting up.

**Resolve** (cache-aside)
1. Decode the short code to an id. If it can't be decoded, return `400`.
2. Look up `url:<code>` in **Redis**. On a hit, redirect immediately without touching Postgres.
3. On a miss, query Postgres by id (`404` if missing), cache the URL in Redis with a 24-hour TTL, then redirect.

**Resilience:** Redis is only an optimization. If it is down, cache reads are treated as misses and cache writes are skipped, so redirects still work from Postgres, just more slowly.

## Design decisions

- **Hashids over plain Base62(id):** my first version (`Base62Encoder.java`, kept in the repo but unused) encoded the raw id, producing sequential that allowed enumeration of every stored URL.Hashids prevents casual sequential scraping, though a CSPRNG/random token.
- **Code derived, never stored:** the short code is computed from the row id, so `shorten()` is a single insert and the code can't drift out of sync with the id.
- **302 instead of 301:** browsers re-request on every click, so each visit reaches the server, which keeps click analytics possible later.
- **New code per request:** shortening the same URL twice creates two independent links, which keeps per-link analytics separate.
- **Validation in the service layer, HTTP mapping in a `@ControllerAdvice`:** the service throws `InvalidShortCodeException` / `UrlNotFoundException`, and the handler maps them to `400` / `404`.
- **DTOs instead of exposing the entity:** prevents mass assignment and decouples the API contract from the DB model.
- **Cache only successful lookups, with a 24-hour TTL:** 404s are never cached, and the TTL bounds memory use and staleness.

## Setup

### Run with Docker (recommended)

**Prerequisite:** Docker Desktop.

1. Clone the repo and copy the example env file:
   ```bash
   git clone https://github.com/amogh-patwari/url-shortener
   cd url-shortener
   cp .env.example .env
   ```
2. Edit `.env` and set `DB_PASSWORD` and `HASHIDS_SALT` (no quotes, spaces, or `$`).
3. Start everything (app, Postgres, Redis):
   ```bash
   docker compose up -d --build
   ```
4. Try it at `http://localhost:8080`:
    - `POST /api/shorten` with `{"url": "https://example.com"}`
    - `GET /api/{code}`

Stop: `docker compose down` (data is kept in the `pgdata` volume).
Stop and delete data: `docker compose down -v`.

> **Note:** Changing `HASHIDS_SALT` later makes previously generated codes undecodable.

**Architecture:** Compose runs three containers (app, Postgres, Redis) on a private network. Only the app's port 8080 is published. Postgres data persists in a named volume, and a Postgres healthcheck ensures the app starts only once the database is ready.

### Run locally without Docker

**Prerequisites:** Java, Maven, PostgreSQL, Docker (for Redis)

1. Create a Postgres database named `url_shortener_db`.
2. Start Redis:
   ```bash
   docker run --name redis-url -p 6379:6379 -d redis:7.2
   ```
3. In `src/main/resources/application.properties`, set:
   ```properties
   spring.datasource.url=jdbc:postgresql://localhost:5432/url_shortener_db
   spring.datasource.username=postgres
   spring.datasource.password=<your-password>
   hashids.salt=<any-string-you-choose>
   spring.data.redis.host=localhost
   spring.data.redis.port=6379
   spring.data.redis.connect-timeout=500ms
   spring.data.redis.timeout=500ms
   ```
4. Run:
   ```bash
   ./mvnw spring-boot:run
   ```

## Tests

```bash
./mvnw test
```

- `UrlServiceTest`: Mockito unit tests (cache hit/miss, invalid code, not found, Redis-down fallback)
- `UrlControllerTest`: MockMvc tests for the HTTP layer (`201`, `302` + `Location`, `400`, `404`)

## Roadmap

- [x] Entity, repository, service layer
- [x] Exception handling (400 / 404)
- [x] REST controller (201 / 302)
- [x] Hashids ID obfuscation
- [x] Redis caching with Postgres fallback
- [x] Rate limiting (Bucket4j)
- [x] Docker Compose setup (app + Postgres + Redis)
- [x] Tests (JUnit, Mockito, Testcontainers)
- [ ] URL validation, custom aliases, click analytics

## Known limitations

- **Rate limiting is single-instance:** buckets live in memory per instance and are never evicted, and clients are identified by `getRemoteAddr()` (behind a proxy, use `X-Forwarded-For`). A multi-instance setup would keep buckets in Redis.
- **Basic URL validation only:** checks URL format in the service layer, but does not yet enforce strict scheme allowlisting (e.g., `http`/`https` only) or reachability checks.
