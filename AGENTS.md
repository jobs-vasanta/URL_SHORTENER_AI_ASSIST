# Agent Instructions: URL Shortener Service

This repository contains a Spring Boot URL shortener service. Follow these instructions when modifying code, tests, or documentation.

## 1. Core Stack and Environment
- Java 17
- Spring Boot 3.2.x
- Spring MVC, Spring Data JPA, Redis, ZooKeeper
- PostgreSQL as the primary database
- Maven as the build tool

## 2. Functional Requirements
- Accept a valid absolute URL and return a short key.
- Reuse an existing short key when the same original URL has already been shortened.
- Resolve a short key back to the original URL through an HTTP redirect.
- Check Redis first and fall back to the database for lookups.
- Persist short URL mappings in the database and keep the cache entries in sync.
- Validate input URLs and reject malformed values.

## 3. API Contract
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
- Returns an HTTP 302 redirect to the original URL when the short key exists.
- Throws an exception for an unknown short key.

## 4. Storage and Caching Rules
- Use PostgreSQL for durable persistence.
- Use Redis for fast cache lookups of short-key and original-URL mappings.
- Prefer checking the cache before the database for reads.
- Reuse an existing database record by original URL rather than inserting duplicates.

## 5. Validation Requirements
- Only absolute URLs with both scheme and host are accepted.
- Reject empty strings and malformed URLs.
- Preserve existing behavior for invalid input by throwing an IllegalArgumentException.

## 6. Implementation Guidelines
- Keep controller logic thin; route HTTP concerns to the service layer.
- Document important methods with Javadoc.
- Add or update tests whenever behavior changes.
- Avoid introducing new runtime dependencies without justification.

## 7. Documentation Expectations
- Keep project-level documentation in the repository root.
- Keep design notes under the docs/ directory when they are architectural or implementation-focused.
- Update the documentation whenever API behavior, storage behavior, or validation rules change.

## 8. Verification Commands
- Run tests with: `mvn test`
- Run locally with: `mvn spring-boot:run`
- Build the Docker image with: `docker build -t urlshorterner:latest .`
 