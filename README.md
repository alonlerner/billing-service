# Billing Service

A subscription billing backend: plans, customers, subscriptions, invoices and payments,
built to handle the hard parts of billing correctly (no double charges, exact money math,
retries when the payment provider fails).

**Status:** Stage 1 (core domain) in progress.

## Tech stack

Java 21 · Spring Boot · PostgreSQL · Liquibase · JPA/Hibernate · Testcontainers · Docker Compose

## Architecture

A modular monolith with hexagonal modules:

- `billing`: plans, customers, subscriptions, invoices
- `payments`: payment methods, payment attempts, payment provider
- `notifications`: event consumer and email stub (planned for stage 3)

Each module keeps its domain logic free of framework code and talks to other modules
only through a public API class.

## Run locally

Requires Java 21 and Docker.

```
docker compose up -d
./mvnw spring-boot:run
```

Health check: http://localhost:8080/actuator/health

## Run tests

```
./mvnw test
```

Integration tests start a real PostgreSQL in Docker with Testcontainers.

## Roadmap

1. Core domain: plans, customers, subscriptions, invoices, synchronous charge through a fake provider
2. Reliability: renewals, retries and dunning, idempotency keys, concurrency safety
3. Events: outbox pattern, Kafka, notifications extracted as a separate service, Redis cache
4. Production: CI with GitHub Actions, AWS deployment, metrics and tracing
5. Extras: proration, revenue reports, AI "explain my bill"