# URL Shortener Project Documentation

## Overview
This project provides a simple URL shortening service built with Spring Boot, JPA, Redis, and ZooKeeper.

## Functional Requirements
- Accept a valid absolute URL and return a short key.
- Reuse an existing short key when the same original URL has already been shortened.
- Resolve a short key back to the original URL through an HTTP redirect.
- Check Redis before falling back to the database for faster lookups.
- Persist short URL mappings in the database and keep cache entries in sync.
- Validate input URLs and reject invalid values with a clear exception.

## API Definition
### POST /api/shorten
Request body:
```json
{
  "url": "https://example.com"
}
```
Response:
```json
{
  "shortKey": "abc123",
  "originalUrl": "https://example.com"
}
```

### GET /api/{shortKey}
Response:
- HTTP 302 redirect to the original URL
- HTTP 400/404 style errors for invalid or unknown short keys

## Data Storage
- Database: PostgreSQL via Spring Data JPA
- Table: short_urls
- Key fields:
  - short_key (unique)
  - original_url (used for duplicate detection)
  - created_at

## Redis Usage
- Redis is used as a read-through cache for short URL lookups.
- Cache entries are populated when a mapping is created or resolved.
- The service checks Redis first for both short-key-to-URL and URL-to-short-key lookups.
- If Redis is unavailable, the system falls back to the database.

## Validation Requirements
- Only absolute URLs with both scheme and host are accepted.
- Empty or malformed URLs must be rejected.
- Duplicate original URLs should return the existing short key instead of creating a new one.

## Sequence Generation
- Short keys are generated using a Base62 encoding strategy.
- ZooKeeper is used as a configurable sequence source when available.
- If ZooKeeper is unavailable, the system falls back gracefully to an in-memory sequence.

## Build and Run
- Build: `mvn test`
- Run locally: `mvn spring-boot:run`
- Docker build: `docker build -t urlshorterner:latest .`
