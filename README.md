# URL Shortener

A backend service that converts long URLs into short, non-guessable codes and redirects visitors to the original link. Built with Spring Boot as a learning project that goes beyond basic CRUD: ID obfuscation, caching, and resilience.

## Status
In progress. Core shorten/resolve pipeline, Hashids obfuscation, Redis caching, rate limiting, and Docker Compose setup are done.

## Tech Stack
- Java, Spring Boot, Maven
- Spring Data JPA + PostgreSQL
- Hashids (reversible ID obfuscation)
- Redis (cache-aside)
- Docker + Docker Compose (multi-stage build, one-command setup)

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
1. The long URL is saved and Postgres generates an auto-increment id.
2. The id is encoded with **Hashids** (salted, reversible), so sequential ids produce scrambled-looking codes that can't be enumerated by counting up.

**Resolve** (cache-aside)
1. Decode the short code to an id. If it can't be decoded, return 400.
2. Look up `url:<code>` in **Redis**. On a hit, redirect immediately without touching Postgres.
3. On a miss, query Postgres by id (404 if missing), store the URL in Redis with a 24-hour TTL, then redirect.

**Resilience:** Redis is only an optimization. If it is down, cache reads are treated as misses and cache writes are skipped, so redirects still work from Postgres, only slower.

## Design decisions
- **Hashids over plain Base62(id):** my first version (`Base62Encoder.java`, kept in the repo, unused) encoded the raw id, which produced sequential, guessable codes and allowed enumeration of every stored URL. Hashids fixes this.
- **302 instead of 301:** browsers re-request every time, so every click reaches the server, which keeps click analytics possible later.
- **Validation in the service layer, HTTP mapping in a `@ControllerAdvice`:** the service throws `InvalidShortCodeException` / `UrlNotFoundException`; the handler maps them to 400 / 404.
- **DTOs instead of exposing the entity:** prevents mass assignment and keeps the API contract independent of the DB model.
- **Cache only successful lookups:** 404s are never cached.
- **TTL of 24 hours:** bounds memory use and limits how stale an entry can get.
- **The short code is derived from the row id with Hashids and never stored, so shorten() does a single insert and the code can’t drift out of sync with the id.

## Known limitations / planned improvements

- `spring.jpa.hibernate.ddl-auto=update` is for local development; production would use Flyway or Liquibase migrations.
- - Secrets are passed via environment variables (`.env`) when running with Docker. Running locally without Docker still reads them from `application.properties`.
- No URL validation on input, no custom aliases, no click analytics yet.
- Rate limits are in-memory and per instance; a multi-instance setup would store buckets in Redis.
- Buckets are never evicted, so the map grows with each new client IP.
- Client identity uses getRemoteAddr(); behind a proxy it should use X-Forwarded-For.
- Each POST /api/shorten creates a new code, even for a URL already shortened (keeps links independent for per-link analytics).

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

Changing `HASHIDS_SALT` later makes previously generated codes undecodable.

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

- `UrlServiceTest`: unit tests with Mockito (cache hit/miss, invalid code, not found, Redis-down fallback).
- `UrlControllerTest`: MockMvc tests for the HTTP layer (201, 302 + `Location`, 400, 404).

## Roadmap
- [x] Entity, repository, service layer
- [x] Exception handling (400 / 404)
- [x] REST controller (201 / 302)
- [x] Hashids ID obfuscation
- [x] Redis caching with Postgres fallback
- [x] Rate limiting (Bucket4j)
- [x] Dockerize app + Postgres + Redis with Docker Compose
- [x] Tests (JUnit, Mockito, Testcontainers)



##Request Path
**Docker setup:** Compose runs three containers (app, Postgres, Redis) on a private network. Only the app's port 8080 is published. Postgres data persists in a named volume, and Postgres has a healthcheck so the app only starts once the database is ready.
