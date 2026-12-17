# Billing Service

Subscription billing backend (portfolio project). Java 21, Spring Boot, Maven, PostgreSQL,
Liquibase (SQL changelogs), JPA/Hibernate (ddl-auto: validate), Testcontainers, Docker Compose.

Design reasoning, edge cases and the stage plan are in `docs/DESIGN.md`. Read it before planning new features.

## Commands
- Start database: `docker compose up -d`
- Run app: `./mvnw spring-boot:run` (uses the `local` profile by default)
- Run tests: `./mvnw test`
- Database shell: `docker compose exec postgres psql -U billing -d billing`
- Reset local database: `docker compose down -v && docker compose up -d`

## Architecture
Modular monolith, hexagonal inside each module. Packages under `com.alonlerner.billing`:
`billing/`, `payments/`, `notifications/`, `shared/`, `platform/`.
Inside a module: `domain/` (no Spring or JPA imports), `application/` (use cases, own the transaction),
`port/` (interfaces), `adapter/in/...`, `adapter/out/...`.
Modules call each other only through their `*Api` class and never read another module's tables.

## Configuration
- Config comes from environment variables. `application.yml` has no defaults for connection settings;
  local defaults live only in `application-local.yml`. Production must fail fast on missing config.
- Never commit secrets. `.env` is git-ignored; `.env.example` documents the variables.

## Conventions
- IDs: UUIDv7 from the `IdGenerator` port. Never `UUID.randomUUID()` in the domain.
- Time: inject `java.time.Clock` (the bean is UTC and ticks in microseconds, as Postgres stores time).
  Never call `Instant.now()`, `LocalDate.now()` or `LocalDateTime.now()` directly. Timestamps are
  `Instant`; any `LocalDate` is derived from an `Instant` in UTC. Hibernate's JDBC time zone is UTC.
- `updated_at` is set by Spring Data auditing (`@LastModifiedDate`) through a `DateTimeProvider`
  that reads the `Clock`.
- Money: the `Money` value object (`BigDecimal` + `java.util.Currency`). Never `double` or `float`.
  Supported currencies: USD, EUR, ILS (all two decimals, matching `NUMERIC(12,2)`).
- Enums: `@Enumerated(EnumType.STRING)`, never ORDINAL.
- JPA entities are separate from domain objects and mapped in `adapter/out/persistence`.
  IDs are assigned (no `@GeneratedValue`); `@Version` uses `Long` (wrapper) so Spring Data detects new entities.
- Validation: in the domain and in database constraints. Uniqueness relies on unique indexes
  (catch the violation, return a clean error); never check-then-insert.
- Plans are immutable: a price change archives the old plan and creates a new one in one transaction.
- No Lombok.

## Database migrations (Liquibase)
- One file per change in `db/changelog/changes/`, zero-padded (`002-...sql`), listed explicitly
  in `db.changelog-master.yaml`.
- Never edit, rename or move a changeset or changelog file after it has been applied; add a new changeset.
- Changeset author stays `alon`.
- Name every constraint: `pk_`, `uq_`, `ck_`, `fk_`, `ix_`.
- Every foreign key gets an index. Other indexes only when a query plan shows they're needed.
- Indexes on tables that already hold data: `CREATE INDEX CONCURRENTLY` in a changeset marked
  `runInTransaction:false`.
- Rollback scripts are for development; in production we fix forward.

## Testing
- Domain: plain JUnit 5 + AssertJ, no Spring, no mocks.
- Use cases: hand-written fakes for ports; Mockito only when a fake is impractical.
- Integration: Testcontainers with `postgres:17`.
- Every use case has tests, including its edge cases.

## How to work in this repo
- For anything beyond a small change, propose a plan first and wait for approval.
- Work in small steps. After each step, stop so I can review, run the tests, and commit. Keep changes small and don't touch unrelated files.
- Don't add dependencies without asking. Show the exact version before adding it.

## Decisions and trade-offs
Before implementing each step, list the design decisions in that step that have real alternatives. For each one give:
- the options (2-3, not more)
- the trade-off of each, in one or two lines
- your recommendation and why
  Then stop and wait for my choice. Do not start coding the step until I answer.

A decision needs my input if it is hard to reverse later (schema, public API, module boundaries, concurrency, money handling) or if reasonable engineers would split on it. For small reversible choices (naming, file layout, helper methods), decide yourself and list them in one line so I can object.

After I decide, add an entry to the decision log in docs/DESIGN.md: the decision, the options considered, why we chose this, and what we gave up.