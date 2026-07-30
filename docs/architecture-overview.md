# Architecture Overview

## Components
- Controller: handles HTTP requests for shortening and redirection
- Service: contains business logic for validation, lookup, and reuse behavior
- Repository: handles persistence of short URL records
- Redis cache: accelerates repeated lookups
- ZooKeeper: provides a configurable distributed sequence source

## Request Flow
1. A client submits a URL to the shorten endpoint.
2. The service validates the URL.
3. The service checks Redis for an existing mapping.
4. If Redis has no entry, the service checks the database.
5. If no mapping exists, the service generates a new short key and persists it.
6. The client receives the short key and can later redirect using the resolve endpoint.
