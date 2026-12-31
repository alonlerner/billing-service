# Billing Service: Design

This document explains what the service does, how it is built, and why. Rules for working in the code
are in `CLAUDE.md`; this file holds the reasoning behind them.

## Contents

1. [Product overview](#product-overview)
2. [Domain model and core flows](#domain-model-and-core-flows)
3. [Edge cases](#edge-cases)
4. [Architecture and project structure](#architecture-and-project-structure)
5. [Tech stack decisions](#tech-stack-decisions)
6. [Schema decisions](#schema-decisions)
7. [Future improvements](#future-improvements)
8. [Stage plan](#stage-plan)
9. [Decision log](#decision-log)

## Product overview

**What it is:** a subscription billing backend, a small version of Stripe Billing. A software company plugs it
into its own product to sell monthly or yearly plans, charge customers on schedule, and handle failed payments
without losing revenue or charging anyone twice.

**Demo scenario:** a fictional SaaS company, "Acme Notes", sells three plans (Free, Pro at $12/month, Team at
$40/month). Acme's app calls the billing service whenever a user signs up, upgrades or cancels. Everything else
(renewals, invoices, retries, emails) happens inside the billing service.

### Who uses it

| User | How they use it | Example |
| --- | --- | --- |
| The client app (Acme's backend) | REST API calls | "Subscribe user 42 to Pro" |
| Acme's finance or support team | Read-only queries and reports | "Why was this customer charged twice last month?" (answer: they weren't) |
| The end customer | Indirectly, through Acme's app and emails | Receives an invoice, a payment-failed email, a cancellation notice |
| Background workers | Scheduled jobs inside the service | Renew every subscription whose period ends today |

### Core functionalities

| Area | What it does | Stage |
| --- | --- | --- |
| Plan catalog | Create and list plans: price, currency, billing interval | 1 |
| Customers and payment methods | Register customers and attach a tokenized fake card (never real card data) | 1 |
| Subscriptions | Subscribe, cancel (now or at period end), track status through a state machine | 1 |
| Invoicing | One invoice per billing period, with line items and a total; draft → open → paid or void | 1 |
| Payments | Charge through a payment provider behind an interface; a fake provider that declines and times out on purpose | 1 |
| Renewals | A background job renews subscriptions when their period ends | 2 |
| Retries and dunning | Retry failed payments on a schedule (1, 3, 7 days), then mark past due and cancel | 2 |
| Safety | Idempotency keys so a retry never charges twice; locking so two workers never renew the same subscription | 2 |
| Events and notifications | Publish `invoice.paid` and `payment.failed`; a separate consumer sends emails (stubbed) | 3 |
| Billing history and reports | Invoice history per customer, invoice detail with every payment attempt, monthly revenue | 1 (history), 5 (revenue) |
| Plan changes | Upgrade or downgrade mid-period, with proration | 5 |
| AI assistant | "Explain my bill" and "why did my payment fail?", answered from real invoice and payment data | 5 |

**Out of scope:** real payment processing, a frontend, user login and multi-tenant accounts, taxes, and multiple
currencies in one invoice.

## Domain model and core flows

### Entities

| Entity | Holds | Notes |
| --- | --- | --- |
| Customer | name, email | Email unique and case-insensitive |
| Plan | name, price (`Money`), billing interval (MONTH/YEAR), status (ACTIVE/ARCHIVED) | Immutable price; a price change creates a new plan |
| PaymentMethod | customer, provider token, brand, last 4 digits, expiry month | No real card data, ever |
| Subscription | customer, plan, payment method, billing interval, status, anchor, period number, current period start/end, cancel at period end, canceled at | Status: incomplete → active or incomplete_expired; active → past_due (stage 2) → canceled (D44, D48). Periods come from the anchor (D45, D46) |
| Invoice | number, subscription, customer, period, line items, total, status, paid at | Status: open → paid / void, created open with all its lines (D47); line items snapshot plan name and price |
| PaymentAttempt | invoice, attempt number, result, provider reference, error | One row per try |
| Event | type, payload, created, published | Outbox pattern (stage 3) |

### Core flows

1. **Subscribe:** customer + payment method + plan → subscription, first invoice, first charge.
2. **Renew:** a background job finds due subscriptions → next invoice → charge.
3. **Charge:** call the payment provider; the fake provider randomly succeeds, declines or times out.
4. **Dunning:** retry failed payments after 1, 3 and 7 days; after the last failure, cancel.
5. **Cancel:** immediately or at period end.
6. **Change plan:** upgrade or downgrade, with proration.
7. **Events:** `invoice.paid` and `payment.failed` are published to a broker; a consumer sends notifications.
8. **Queries:** billing history, invoice detail, monthly revenue.
9. **AI:** "explain my bill" and "why did my payment fail?", from real invoice and payment data.

**The fake payment provider** is a feature, not a shortcut: it fails on purpose (configurable decline and
timeout rates) so the retry, idempotency and recovery logic is exercised for real.

## Edge cases

Most of the design effort goes into these cases, not the happy path. The hardest ones are marked **(key)**.

| Area | Edge case | How the service handles it |
| --- | --- | --- |
| Plan catalog | A plan's price changes while customers are subscribed | Plans are immutable: create a new plan version; existing subscribers keep their price |
| Plan catalog | A plan is deleted while it has active subscriptions | Archive instead of delete: no new signups, existing ones continue |
| Plan catalog | Price is negative or has more than 2 decimals | Reject at validation with a clear error |
| Customers and payment methods | The same customer is created twice (double click, client retry) | Idempotency key on create, plus a unique constraint on email |
| Customers and payment methods | The card on file expires | Charge fails as a decline; dunning starts; the customer is asked to update the card |
| Customers and payment methods | The default card is removed while a subscription is active | Block the removal, or require a replacement first |
| Subscriptions | The client sends "subscribe" twice | Idempotency key returns the first result; only one live (incomplete or active) subscription per customer (D49) |
| Subscriptions | The first charge fails at signup | No active subscription: it is kept as incomplete_expired with a void invoice (D44), and the API returns 400 with the decline code (D60) |
| Subscriptions | Cancel an already canceled subscription, or renew a canceled one | The state machine rejects invalid transitions with a clear error |
| Subscriptions | "Cancel at period end", then the customer changes their mind | Allow undoing the cancellation until the period ends |
| Invoicing | **(key)** Subscribed on Jan 31: when is the next renewal? | Feb 28/29, then back to the 31st when it exists; store the original anchor day and test it |
| Invoicing | Period boundaries and time zones | Every timestamp in UTC; the period end is defined precisely |
| Invoicing | Line items don't add up to the total after rounding | `BigDecimal`, round once per line, and a test that total = sum of lines |
| Invoicing | Someone edits an invoice after it was sent | Open invoices are immutable: void and issue a new one |
| Invoicing | Free plan or a 100% discount | Zero-amount invoice is marked paid with no charge |
| Payments | **(key)** The provider times out: did the charge go through or not? | Don't retry blindly. Retry with the same idempotency key, or ask the provider for the result first |
| Payments | **(key)** The charge succeeded but the service crashed before saving it | Record the attempt before calling the provider; a reconciliation job finds signups left incomplete and resends an unresolved attempt with the same idempotency key (D70) |
| Payments | Different kinds of decline | Retry soft declines (insufficient funds); never retry hard ones (stolen card, closed account) |
| Renewals | **(key)** Two workers try to renew the same subscription | Lock the row (`SELECT ... FOR UPDATE SKIP LOCKED`); a unique index on (subscription, period start) over non-void invoices as the last line of defense (D50) |
| Renewals | The job crashes halfway through the batch | Each subscription is renewed independently, so a rerun picks up only what's left |
| Renewals | The service was down for 3 days | Catch up on missed renewals, but bill each period once |
| Renewals | The customer cancels while their renewal is running | The lock prevents the race; status is checked again inside the transaction |
| Retries and dunning | The customer updates their card during dunning | Retry right away with the new card instead of waiting for the next scheduled try |
| Retries and dunning | The invoice gets paid while a retry is still scheduled | Before every retry, check that the invoice is still open |
| Retries and dunning | The subscription is canceled while retries are pending | Cancel the pending retries and void the open invoice; never charge a canceled subscription (stage 2) |
| Safety | The same idempotency key arrives with a different request body | Reject it (409 or 422); it is most likely a client bug |
| Safety | How long are idempotency keys kept? | 24 hours, documented |
| Events and notifications | **(key)** The database commit succeeds but publishing the event fails | Outbox pattern: write the event in the same transaction, publish it separately |
| Events and notifications | The same event is delivered twice | Consumers deduplicate by event id |
| Events and notifications | Events arrive out of order | Consumers check current state (invoice status) instead of trusting order |
| Events and notifications | The email service is down | Retry in the consumer; billing never waits on email |
| Billing history and reports | A customer has thousands of invoices | Paginate every list endpoint |
| Billing history and reports | Which month does revenue belong to? | By paid date, in UTC; voided invoices excluded |
| Plan changes | Upgrade in the middle of a period | Charge the prorated difference for the remaining days; one rounding rule, tested |
| Plan changes | Downgrade in the middle of a period | Credit the difference to the next invoice instead of refunding |
| Plan changes | Change plan while past due | Blocked until the open invoice is paid |
| AI assistant | The model invents an amount or a date | Answers only from data the service passes in; numbers come from the database, not the model |
| AI assistant | A customer asks about someone else's invoice | Data is loaded only for the authenticated customer before calling the model |
| AI assistant | The LLM API is slow or down | Time out and return a plain summary built from the data |

## Architecture and project structure

A **modular monolith**: one deployable application, split into modules by business area, with a
**hexagonal** (ports and adapters) structure inside each module. The domain logic sits in the center with no
framework code; databases, HTTP and the payment provider connect through interfaces.

```
src/main/java/com/alonlerner/billing/
  BillingApplication.java
  billing/                       # module: plans, customers, subscriptions, invoices
    domain/                      # entities, value objects, state machines (no Spring, no JPA)
    application/                 # use cases: SubscribeCustomer, RenewSubscriptions, CancelSubscription
    port/                        # interfaces: SubscriptionRepository, InvoiceRepository, EventPublisher
    adapter/in/web/              # REST controllers + request/response DTOs
    adapter/in/scheduler/        # renewal and retry jobs (stage 2)
    adapter/out/persistence/     # JPA entities, Spring Data repositories, entity <-> domain mappers
    BillingApi.java              # public API other modules may call
  payments/                      # module: payment methods, payment attempts, provider
    domain/  application/  port/
    adapter/out/provider/        # FakePaymentProvider (declines and timeouts on purpose)
    adapter/out/persistence/
    PaymentsApi.java             # charge(invoiceId, customerId, paymentMethodId, amount) -> ChargeResult
  notifications/                 # module: event consumer + email stub (stage 3, extracted later)
  shared/                        # Money, Email, IdGenerator, ID types used across modules
  platform/                      # config (Clock, IdGenerator adapter), outbox publisher, error handling
src/main/resources/
  application.yml, application-local.yml
  db/changelog/                  # Liquibase SQL changelogs
src/test/java/com/alonlerner/billing/
  ...                            # unit (domain), use case (fakes), integration (Testcontainers)
docker-compose.yaml
```

**Boundary rule:** a module calls another module only through its `*Api` class, and never reads another
module's tables. A Spring Modulith verification test fails the build if any code breaks this.

**How modules talk:** billing → payments is a synchronous call (billing needs the charge result right away).
Billing → notifications is asynchronous, through events and the outbox, because billing never waits on email.
That asynchronous boundary is why notifications is the first module to be extracted into its own service.
Payments never calls billing (D25), so billing coordinates every check that needs customer or subscription data,
such as confirming the customer exists before a card is added.

**Design rules from day one:**

- Money is a `Money` value object (`BigDecimal` + currency) everywhere, never `double`.
- The payment provider sits behind an interface, injected into use cases: the fake one in tests and development.
- State changes only through methods that enforce the rules; no setting `status` directly.
- Every write that charges money goes through one use case, so idempotency is added in one place.

### First-draft API (stage 1)

Every path is under `/v1` (D18). Errors are Problem Details with a `code` (D15, D16), and lists are paginated
with a cursor (D14).

| Method | Path | Does |
| --- | --- | --- |
| POST | `/v1/customers` | Create a customer |
| GET | `/v1/customers/{id}` | Customer detail |
| POST | `/v1/customers/{id}/payment-methods` | Add a fake card |
| POST | `/v1/plans` | Create a plan |
| GET | `/v1/plans` | List plans, optionally by status |
| GET | `/v1/plans/{id}` | Plan detail |
| POST | `/v1/plans/{id}/archive` | Archive a plan: no new signups, existing subscriptions continue |
| POST | `/v1/plans/{id}/change-price` | Archive the plan and create its successor with the new price, in one transaction |
| POST | `/v1/subscriptions` | Subscribe: creates subscription + first invoice + charge. 201 when paid, 400 when declined, 202 while the outcome is unknown (D60) |
| GET | `/v1/subscriptions/{id}` | Subscription status and current period |
| POST | `/v1/subscriptions/{id}/cancel` | Cancel an active subscription: `{"when": "NOW"}` or `{"when": "PERIOD_END"}` (D64) |
| POST | `/v1/subscriptions/{id}/undo-cancel` | Withdraw a cancellation scheduled for the period end (D64) |
| GET | `/v1/customers/{id}/invoices` | Billing history, newest first (D68) |
| GET | `/v1/invoices/{id}` | Invoice detail with its lines and payment attempts (D67) |

## Tech stack decisions

Every component was chosen against at least two alternatives.

| Component | Choice | Alternatives considered | Why this one | Trade-off accepted |
| --- | --- | --- | --- | --- |
| Architecture | Modular monolith, hexagonal inside each module; extract notifications in stage 3 | Layered monolith; microservices from day one | Clear business boundaries and a domain testable without a database; one transaction for charge + save; services extracted where an async boundary already exists | More structure and mapping code up front; boundaries need a Spring Modulith test to stay enforced |
| Language and framework | Java 21 + Spring Boot | Python + FastAPI; C# + ASP.NET Core | Strong typing protects money and state; mature transaction, locking and messaging support; the standard stack for financial backends | Slower start and more boilerplate than Python; Spring's learning curve |
| Build tool | Maven | Gradle; Gradle multi-module | The default in enterprise codebases; every `pom.xml` reads the same | Slower builds and verbose XML; module boundaries enforced by a test, not by the build |
| Database | PostgreSQL | MySQL; Oracle (MongoDB ruled out: billing needs multi-row transactions) | Strong transactions, `SELECT ... FOR UPDATE SKIP LOCKED` for workers, exact `NUMERIC` for money | Not Oracle, which some banks run; the concepts (isolation, locks, indexes) carry over |
| API layer | REST with Spring Web | GraphQL; gRPC | Simple for any client; one inbound adapter per module | No strongly typed contract like gRPC; fixed response shapes instead of GraphQL's flexible queries, which this API doesn't need |
| Data access | Spring Data JPA with Hibernate; a native `SKIP LOCKED` query for renewals; JPA entities separate from domain objects | jOOQ; plain JdbcTemplate | Fast CRUD; explicit SQL where locking matters; the domain stays free of JPA | Hidden SQL (N+1 queries, lazy-loading errors) must be watched with SQL logging; mapping code between entities and domain objects |
| Database migrations | Liquibase with SQL-format changelogs; Hibernate in `validate` mode | Flyway; Hibernate auto-generated schema | Plain Postgres SQL with versioned history; `validate` catches entity/schema drift at startup | A little more setup than Flyway. Auto-generated schema rejected: no history and it can alter data silently |
| Testing | JUnit 5 + AssertJ; Mockito sparingly (hand-written fakes preferred); Testcontainers | H2 in-memory database; embedded Postgres | Domain tests need no mocks; integration tests run on real Postgres, so locking and money behave exactly as in production | Docker required; each test run spends a few seconds starting containers |
| Containers and local setup | Docker + Docker Compose; multi-stage Dockerfile; Kubernetes manifests on kind in stage 4 | Local Kubernetes from day one; Podman | One command runs the whole system; Testcontainers needs Docker anyway | No production-like orchestration until stage 4; Docker Desktop is memory-heavy once Kafka runs |
| Background jobs | Spring `@Scheduled` + `SKIP LOCKED`; retry timing stored in own tables (`next_retry_at`) | Quartz; Temporal | No extra library; many app copies can run with no overlap; the locking logic is explicit | Batching, error handling and lag monitoring are built by hand; no durable workflow engine (Temporal is the larger-scale answer) |
| Message broker (stage 3) | Kafka locally (Docker Compose, Testcontainers); no MSK on AWS | RabbitMQ; AWS SQS + SNS | Fits events ("this happened") and allows replay | More concepts and heavier to run; at-least-once delivery means consumers must deduplicate; the AWS setup differs from local (no broker, or an SQS adapter behind the same `EventPublisher` port) |
| Idempotency and cache | Idempotency keys in a Postgres table (stage 2); Redis caches the plan catalog (stage 3) | Redis for both; Postgres only, no cache | The key is saved in the same transaction as the charge, so a crash can't cause a double charge (Redis keys could); cache only where staleness is harmless, measured before and after | Two systems to run; a scheduled job deletes old keys, which Redis would expire on its own |
| API documentation | springdoc-openapi (spec + Swagger UI) | Contract-first OpenAPI; Postman collection | Generated from the controllers, never stale; the API can be tried in a browser | The spec follows the code instead of being designed first |
| CI/CD | GitHub Actions | GitLab CI; Jenkins | Next to the code, free for public repos; the pipeline YAML is written by hand (build, tests, image, deploy) | Tied to GitHub |
| Cloud (stage 4) | AWS ECS Fargate + RDS Postgres; budget alert first; torn down after demos | AWS App Runner; AWS EKS | A real production pattern (IAM, networking, secrets, logs) within free-tier credits | Costs money while running; no managed Kubernetes (covered locally with kind) |
| Observability | Micrometer + Prometheus + Grafana; OpenTelemetry tracing once notifications is extracted; structured JSON logs | ELK stack; CloudWatch only | Metrics for charges, declines, retries and job lag; tracing across services | More containers to run locally; log search weaker than ELK |
| LLM (stage 5) | Hosted API + a templated summary as fallback | Local model via Ollama; template only | Best answers with little setup; numbers always come from the database; the fallback covers the LLM-down case | Per-call cost and an external dependency; the customer's own invoice data leaves the system for the API call |

## Schema decisions

| # | Decision | Chosen | Alternatives considered | Why, and the trade-off accepted |
| --- | --- | --- | --- | --- |
| 1 | ID type (all tables) | UUIDv7, generated in Java behind an `IdGenerator` interface | UUIDv4; BIGSERIAL | Unguessable, the domain has the ID before saving, and time-ordered so index inserts stay sequential. Cost: 16 bytes, a small library, and the ID reveals its creation time |
| 2 | Customer email | Unique and case-insensitive: `lower(email)` unique index; emails stored normalized by an `Email` value object | Not unique (B2B accounts); `citext` column type | Blocks duplicate customers before idempotency keys exist (stage 2). Cost: one billing account per email; in B2B this would be dropped in favor of idempotency |
| 3 | Deleting customers | No delete endpoint; personal data anonymized on a privacy (GDPR) request, financial rows kept | Hard delete; soft delete | Billing history must be kept, and foreign keys would block deletes anyway. No filter to forget on every query |
| 4 | Customer name | One `name` field | First + last name; legal name + display name | Works for every naming convention and for companies; invoices only need one name. Cost: no reliable first name for email greetings |
| 5 | Plan price changes | Plans are immutable: a price change creates a new plan and archives the old one. Invoice lines snapshot plan name and amount; the currency is stored once, on the invoice (D52)| Update in place; separate products and prices tables | Existing subscribers keep their price, history stays intact, and invoices never change after the fact. Cost: one product appears as several plan rows, so reporting by product needs grouping |
| 6 | Money storage | `NUMERIC(12,2)` columns; a `Money` value object (amount + currency) enforces rounding | `BIGINT` minor units (cents); `NUMERIC(19,4)` | Exact, readable in SQL, maps to `BigDecimal`. Cost: assumes 2 decimal places, which breaks for currencies like the yen (0) or the Bahraini dinar (3); fine while multi-currency is out of scope |
| 7 | Billing interval | `VARCHAR` with a CHECK (MONTH, YEAR); Java enum stored with `@Enumerated(EnumType.STRING)`, never ORDINAL | Native Postgres ENUM; interval unit + count | Readable, keeps bad data out, easy to change with a new changeset. Native ENUMs can't drop values and need extra Hibernate mapping. Cost: no "every 3 months" plans yet |
| 8 | Archiving plans | `status` column (ACTIVE, ARCHIVED) with a CHECK | `is_active` boolean; `archived_at` timestamp; status + `archived_at` | Clear in queries and open to more states (e.g. DRAFT) without a redesign. Cost: doesn't record when a plan was archived |
| 9 | Plan name uniqueness | Partial unique index on `lower(name) WHERE status = 'ACTIVE'` | No constraint; unique across all plans | One active "Pro" at a time while archived versions coexist, which fits immutable plans. Cost: a price change must archive the old plan before creating the new one, in the same transaction |
| 10 | Free plans | A free plan is a $0 plan (`price_amount >= 0`); $0 invoices are marked paid without calling the provider | Require price > 0 and treat free users as having no subscription; allow $0 but skip invoices | One code path for every plan; free users keep history and upgrade by changing plans. The $0 rule lives in one place, the charge step. Cost: $0 invoices in the data |
| 11 | Who sets `created_at` | Java sets it through an injected `Clock`; `DEFAULT now()` stays as a safety net for rows inserted by hand. The domain never calls `Instant.now()` directly | Database only; Java only | Tests control time with a fixed `Clock`, so date edge cases (Jan 31 renewal, 3-day outage) are deterministic. Cost: relies on code to set it, and app server clocks can differ slightly |
| 12 | `updated_at` and `version` | Both on customers and plans; `version` drives optimistic locking with JPA `@Version` | Customers only; neither until needed | Lost updates are caught from day 1 and no migration later. Optimistic locking for rare conflicts (edits), pessimistic `SELECT ... FOR UPDATE` for frequent ones (renewal workers). Cost: two barely-used columns on plans |
| 13 | Where validation lives | Both: the domain validates first with clear errors; CHECK constraints and unique indexes are the last line of defense. Uniqueness is enforced only by the database, and the code turns the violation into a clean error | Domain only; database only | Defense in depth: bad data can't arrive through manual fixes or bugs. A check-then-insert in Java races under concurrency, so only the index guarantees uniqueness. Cost: rules duplicated in two places; integration tests catch drift |
| 14 | Indexes | Only primary keys and the two unique indexes for now. For later tables: every foreign key gets an index; other indexes only when `EXPLAIN ANALYZE` shows a query needs one | Add likely indexes up front | Existing indexes cover every stage 1 query; each extra index slows writes and must be justified. Postgres doesn't index foreign keys automatically, so joins and parent deletes need them |
| 15 | Currency column | `VARCHAR(3)` with `CHECK (currency IN ('USD', 'EUR', 'ILS'))`; `Money` uses `java.util.Currency` | `CHAR(3)` + format CHECK; `VARCHAR(3)` + format CHECK; currencies table | Every accepted currency has 2 decimals, so `NUMERIC(12,2)` is correct for all of them; no CHAR padding or special Hibernate mapping. Cost: a new currency needs a migration, which is where minor units get revisited |
| 16 | Who refreshes `updated_at` | The app: Spring Data auditing (`@LastModifiedDate`) with a `DateTimeProvider` that reads the `Clock` | Database trigger; trigger only when the app didn't set it | Keeps the single rule that time comes from the `Clock`, so tests control it; a trigger would override the app's value and hide behavior from the Java code. Cost: manual SQL updates must set `updated_at` themselves |
| 17 | Constraint naming | Every constraint named: `pk_`, `uq_`, `ck_`, `fk_`, `ix_` prefixes | Postgres auto-generated names | Migrations that change a rule don't depend on generated names, and violations map to clear API errors. Cost: a little more SQL |

## Future improvements

- **Soft delete for customers:** add `status` (ACTIVE / CLOSED) or `deleted_at` when a real "close account"
  feature exists. Every query must then filter closed customers, and a closed customer's email may need to become
  reusable (a partial unique index on active customers only).
- **Display name for customers:** an optional `display_name` beside the legal name, for email greetings and
  B2B customers that are companies.
- **Products and prices:** split plans into a `products` table ("Pro" once) and a `prices` table (each price
  over time and per currency), as Stripe does. Cleaner reporting by product, natural price versioning and one
  plan sold in several currencies, at the cost of two tables and more joins. Until then a plan has exactly one
  price and currency, so selling "Pro" in another currency means a separately named plan (for example "Pro EUR").
- **Money in minor units:** store amounts as `BIGINT` minor units plus a currency exponent table before
  supporting currencies with 0 or 3 decimal places.
- **Interval count:** add `interval_count` (default 1) beside the unit to support quarterly or every-2-weeks
  plans; existing rows stay valid.
- **Archive timestamp:** add `archived_at` beside `status` for audits, with a CHECK that status is ARCHIVED
  exactly when `archived_at` is set; one migration can backfill it.
- **Pinned image versions:** local development floats on `postgres:17` (minor releases are bug and security
  fixes only). In production, pin an exact version or image digest and bump it deliberately through CI, using
  the same version in Docker Compose and Testcontainers.
- **Connection pool sizing:** Hikari defaults (10 connections, 30-second wait) are fine for now. Size the pool
  deliberately in stage 2, when renewal workers share connections with API requests (consider a separate pool
  for workers), and in stage 4, where app copies times pool size must stay under the RDS connection limit.
- **Securing Actuator:** only `health` and `info` are exposed, with no health details. When Spring Security or a
  public deployment arrives (stage 4), decide who can see each endpoint, and expose `prometheus` behind
  authentication.

## Stage plan

**Stage 1: Core**

- [x] Repo, README, Docker Compose, Postgres + Liquibase migrations
- [x] Domain layer: `Money`, `Email`, `IdGenerator`, `Plan`, `Customer`
- [x] Customers, plans, payment methods, subscriptions, invoices: persistence and REST API
- [x] Subscribe flow with a direct (synchronous) charge through the fake provider
- [x] Subscription and invoice state machines
- [x] Unit tests + integration tests against Postgres

Subscriptions and invoices are built in layered slices (D43), each its own plan with its own decisions:

| # | Slice | Content |
| --- | --- | --- |
| 1 | Subscription and invoice domain | `Subscription` state machine, billing periods from the anchor, `Invoice` with lines and total |
| 2 | Persistence | Migration for subscriptions, invoices and invoice lines; JPA entities and adapters |
| 3 | Charging (payments) | `PaymentAttempt`, the `payment_attempts` table, `PaymentsApi.charge`; the fake provider declines and times out |
| 4 | Subscribe | The subscribe use case, `POST /v1/subscriptions`, `GET /v1/subscriptions/{id}` |
| 5 | Cancel | Cancel now, at period end, and undo |
| 6 | Billing history | Invoice history per customer, invoice detail with payment attempts |

**Stage 2: Reliability**

- [ ] Reconciliation job: activate or expire subscriptions left INCOMPLETE by a timeout, an error or a crash (D70)
- [ ] Renewal job and retry worker; the job also cancels subscriptions whose scheduled cancellation is due (D65)
- [ ] Retries with backoff, dunning schedule, past_due → canceled
- [ ] Idempotency keys on charge requests (no double charging)
- [ ] Concurrency safety: two workers can't renew the same subscription

**Stage 3: Events and caching**

- [ ] Outbox table, publisher, `invoice.paid` / `payment.failed` events on Kafka
- [ ] Notifications extracted into a separate service consuming the events
- [ ] Redis: cache the plan catalog (measure latency before and after)

**Stage 4: Production**

- [ ] CI: build and tests on every push (GitHub Actions)
- [ ] Deploy to AWS (ECS Fargate + RDS Postgres)
- [ ] Structured logs, metrics and tracing
- [ ] Kubernetes manifests for the same setup, running locally on kind

**Stage 5: Extras**

- [ ] AI "explain my bill" endpoint
- [ ] Plan changes with proration
- [ ] Monthly revenue report

## Decision log

Decisions made during implementation, newest last. Each entry: decision, options considered, why, what we gave up.

### 2026-12-16: Stage 1 domain layer

| # | Decision | Chosen | Alternatives considered | Why, and what we gave up |
| --- | --- | --- | --- | --- |
| D1 | `Money` type | A Java `record` (amount + currency) | A final class with private fields | Immutable and value-based equality with almost no code, and it is a plain value object. Cost: the canonical constructor is public, so validation and normalization must live inside it |
| D2 | Decimal places in `Money` | Normalize to scale 2 with `RoundingMode.UNNECESSARY`: a value with more than 2 decimals is rejected, not rounded | Round silently to 2 decimals | A wrong price never changes quietly; the caller sees the error. Cost: callers must round on purpose where rounding is intended (proration, later) |
| D3 | Rounding mode constant | `HALF_UP`, defined once as the rounding constant for deliberate rounding | `HALF_EVEN` (banker's rounding) | Matches what customers and invoices expect (0.5 rounds up). Cost: over very large volumes `HALF_EVEN` gives less bias; irrelevant at this scale |
| D4 | Archiving an already archived plan | Throws `InvalidStateTransitionException` | Treat it as a no-op | Same rule as the other state machines: an invalid transition is an error the caller should hear about. Cost: a client that retries an archive request gets an error on the retry, which idempotency keys address later |
| D5 | Domain exceptions | A `DomainException` base class with `DomainValidationException` and `InvalidStateTransitionException` beneath it | One exception type for everything; plain `IllegalArgumentException` and `IllegalStateException` | One base type lets the web layer map every domain error to an HTTP response in one place, and each subtype means something specific. Cost: a few more classes |
| D6 | Creating domain objects | Static factories: `Plan.create(...)` for new objects (validates, assigns ID and time) and `Plan.restore(...)` for loading from the database (no validation, no new ID) | Public constructors | Names say what is happening, and loading old rows never re-runs rules or generates new IDs. Cost: two entry points to keep consistent |
| D7 | Where `PlanId` lives | `billing/domain`, next to `Plan` | `shared/` | Only the billing module owns plans; other modules refer to a plan through `BillingApi`, so the ID type is not shared. Cost: if another module ever needs it, it moves to `shared/` then |
 
### 2026-12-17: Customer domain

| # | Decision | Chosen | Alternatives considered | Why, and what we gave up |
| --- | --- | --- | --- | --- |
| D8 | What follows `shared/` and `Plan` | The `Customer` domain class | `Plan` persistence first | Finishes the domain item in a small step, and persistence can then cover both classes. Cost: mapping and database constraints are exercised later |
| D9 | Changing a customer's name or email | No change methods yet | `rename` and `changeEmail` now | Nothing in the first-draft API calls them. Cost: they must be added with an update endpoint |
| D10 | GDPR anonymization (schema decision 3) | Add it when a feature needs it | `anonymize()` now | Avoids choosing placeholder values with no use case to test them against. Cost: the rule lives only in this document for now |

### 2026-12-17: Stage 1 persistence and REST API (customers and plans)

| # | Decision | Chosen | Alternatives considered | Why, and what we gave up |
| --- | --- | --- | --- | --- |
| D11 | Scope of the persistence and REST work | Customers and plans first, with the shared pieces every endpoint reuses (error responses, auditing, pagination, test setup) | All five entities (adding payment methods, subscriptions, invoices) in one plan | Only customers and plans have a domain model and a schema; the others need their domain, a migration and state machines first. Cost: the stage item stays open, and the shared pieces are designed with only two entities in view |
| D12 | Plan endpoints | Also `POST /v1/plans/{id}/archive` and `POST /v1/plans/{id}/change-price` | First-draft endpoints only (create, get, list) | The immutable-plan rule, the partial unique index and the flush order of a price change are tested on real Postgres now. Cost: a larger plan, and two action-style endpoints (the same style as `/subscriptions/{id}/cancel`) |
| D13 | Money in JSON | `{"amount": "12.00", "currency": "USD"}`, the amount as a decimal string | A JSON number; integer minor units (as Stripe does) | Exact and identical to `Money` and `NUMERIC(12,2)`; JavaScript clients never turn it into a float. Cost: clients parse a string, and the format differs from Stripe's |
| D14 | Pagination | Cursor by ID: `limit` and `startingAfter`, returning `{"data": [...], "hasMore": true}` | Offset (`page`/`size` with Spring Data `Pageable`); no pagination for plans yet | UUIDv7 IDs are time-ordered, so the primary key gives a stable order with no skips or duplicates when rows are added, and deep pages stay fast. Cost: no total count and no jumping to page N |
| D15 | Error response format | RFC 9457 Problem Details (`application/problem+json`, Spring's `ProblemDetail`) plus a `code` field | A custom envelope, `{"error": {"code", "message"}}` | Spring builds it natively, and framework errors (unreadable JSON, 405, 415) share the same shape. Cost: standard fields (`type`, `title`) of little use |
| D16 | HTTP status for bad input | 400 for unreadable requests and broken domain rules alike; 409 for conflicts (duplicates, invalid transitions, stale versions). An error reports only the first rule that failed: one `code`, no per-field list | 422 for broken domain rules, 400 only for unreadable requests | One status means "fix your request" and the `code` says what to fix, as in Stripe; the domain stops at the first broken rule. Cost: the status alone doesn't separate syntax errors from rule violations, and a request with several mistakes takes several round trips to fix |
| D17 | Optimistic locking | `version` stays in the persistence adapter: an update changes the JPA entity loaded in the same transaction, Hibernate checks the version on flush, and a stale version returns 409 | Domain objects carry `version`, and the adapter merges with it | The domain stays free of persistence state, and stage 1 has no client-editable fields. Cost: it only catches overlapping transactions. A lost update across requests (a client reads, then writes later based on stale data) goes undetected; that needs ETag/If-Match later, which brings the version into the API |
| D18 | URL versioning | `/v1` prefix on every path | No prefix, as in the first draft | Free to add now, and a breaking v2 can run beside v1 later, while adding a prefix afterwards would break every client. Cost: an extra path segment on every call |
| D19 | Currency on a price change | `change-price` may change the currency: the successor plan takes the new `Money` as given | Same currency only (a different currency is rejected) | A price is amount plus currency, so moving a plan to another currency is a price change like any other, and existing subscribers keep the old plan. Cost: with one active plan per name, a plan can't be sold in two currencies at once (that needs products and prices, see Future improvements), and reports by plan name mix currencies across versions |

### 2026-12-17: Fixes found while building the customer API

| # | Decision | Chosen | Alternatives considered | Why, and what we gave up |
| --- | --- | --- | --- | --- |
| D20 | Characters that can't be stored, in names and emails | The domain rejects control characters and unpaired surrogates (`customer.name_invalid`, `plan.name_invalid`, `email.invalid`) | Leave them to the database | Postgres cannot store NUL, so the insert failed with a 500 for a client mistake (D16), and an unpaired surrogate was silently saved as `?`. Cost: one more rule in each class, and a name can't contain a tab or a line break |
| D21 | Timestamp precision | The `Clock` bean ticks in microseconds, as `TIMESTAMPTZ` stores them | Truncate in each `create` factory | A value returned on create matches the value read back later, fixed in one place for every entity. Cost: code that uses another clock has to handle precision itself |

### 2026-12-17: Input safety before the plan endpoints

| # | Decision | Chosen | Alternatives considered | Why, and what we gave up |
| --- | --- | --- | --- | --- |
| D22 | Amounts that are expensive to process | `Money` counts decimals before rescaling, and amount text over 32 characters is rejected (`money.invalid_amount`) | Leave it | Rescaling `"1E-100000000"` held a thread for more than 20 seconds, so a few requests could stall the service. Cost: an absurdly long but valid spelling of an amount is rejected |
| D23 | JSON types for string fields (implemented with the plan endpoints) | Strings only, on every string field: a number or boolean is a 400 `request.malformed` | Strict for `amount` only; accept numbers | One consistent contract that matches D13, set while there are no clients; loosening it later is safe, tightening it would not be. Cost: a client that sends `"name": 123` or `"amount": 12.50` must quote it |

### 2026-12-17: Personal data in logs

| # | Decision | Chosen | Alternatives considered | Why, and what we gave up |
| --- | --- | --- | --- | --- |
| D24 | Customer emails in database error logs | Turn off Hibernate's `org.hibernate.orm.jdbc.error` logger | Leave it on | A duplicate signup logged `Key (lower(email::text))=(...)`, putting personal data in the logs for an expected 409. Cost: Hibernate's other database warnings are lost too. An unexpected database error is still logged in full by the API's error handler, and may quote values |

### 2026-12-18: Module boundary verification

| # | Decision | Chosen | Alternatives considered | Why, and what we gave up |
| --- | --- | --- | --- | --- |
| D25 | Dependency direction between billing and payments | Billing → payments only. Payments accepts the `CustomerId` it is given and never calls billing; billing coordinates anything that needs customer or subscription data, and owns `/v1/customers/{id}/payment-methods` | Both directions, with billing defining a `PaymentGateway` port that payments implements; payments owns the endpoint and relies on a foreign key to `customers` | No cycle, and it follows the synchronous charge call. Card removal will need subscription data too, so billing coordinating fits. Cost: a payments resource is served by billing's controller, and payments can't check on its own that a customer exists |
| D26 | How strict the Spring Modulith check is | Default `verify()` plus an explicit `allowedDependencies` list in every module's `package-info.java` | Default `verify()` only (no cycles, no access to internal packages) | The intended direction is written down and enforced: the build fails if payments or shared ever imports billing. Cost: `spring-modulith-api` at compile scope for the annotations, and each new dependency between modules must be added to the list on purpose |
| D27 | Billing's use of `platform.persistence.ConstraintViolations` | `platform.persistence` is a named interface; `platform.web`, `config` and `id` stay internal | Make `platform` an open module; copy the helper into each module's persistence adapter | Only what modules actually use is visible, without duplicated code. Cost: one annotation, and everything in the package is visible (including `JpaAuditingConfig`) |
| D28 | Enforcing the hexagonal layer rules | An ArchUnit rule in `ModularityTest`: classes in `domain/` and `shared/` don't depend on Spring, Jakarta Persistence or Hibernate. `package-info` is excluded, since it holds the module declaration | Modulith checks only, with domain purity left as a convention | Turns a CLAUDE.md rule into a build failure, using the ArchUnit (1.5.1) that `spring-modulith-core` already brings in. Cost: one more test, and it relies on a transitive test dependency rather than a declared one |

### 2026-12-18: Payments module and the PaymentMethod domain

| # | Decision | Chosen | Alternatives considered | Why, and what we gave up |
| --- | --- | --- | --- | --- |
| D29 | Which card a subscription charges | The subscription stores the payment method it charges, chosen at subscribe (core flow 1); there is no customer default card | A default card per customer (`is_default` flag, one per customer by a partial unique index); both, a subscription's card overriding the customer's default (as Stripe does) | One rule, matching the subscribe flow already designed; updating the card during dunning switches the subscription's card. Cost: a customer with several subscriptions updates each one. A default card can be added later with a safe migration |
| D30 | Card fields | Provider token, brand (`CardBrand`: VISA, MASTERCARD, AMEX, OTHER), last 4 digits and expiry (`YearMonth`). `create` rejects a card whose expiry month has ended in UTC | Token and last 4 digits only | Responses can show "Visa •••• 4242, 12/27", and an expired card is refused when it is added. Expiry can't be backfilled for cards stored without it. Cost: more validation and columns, and details that duplicate what the provider knows. A card that expires later still shows up as a provider decline |
| D31 | Removing a card | Not yet; added with a removal endpoint, as a status (ACTIVE, DETACHED) and `detach()`, since subscriptions and payment attempts will reference cards | Status and `detach()` now; hard delete | Nothing in the first-draft API removes a card (same reasoning as D9). Adding a `status` column defaulting to ACTIVE is a safe migration. Cost: the removal rules live only in this document for now |
| D32 | Where `PaymentMethodId` lives | The payments module's top-level package, as part of its public API | `shared/`, like `CustomerId`; `payments/domain`, like `PlanId` (D7) | Billing may depend on payments (D25), so the type needs no shared home; `CustomerId` is in `shared/` only because payments can't depend on billing. In `domain/` the Modulith test would block billing from using it. Cost: a payments domain class imports from its module's API package |

### 2026-12-18: Payment method persistence

| # | Decision | Chosen | Alternatives considered | Why, and what we gave up |
| --- | --- | --- | --- | --- |
| D33 | What the `token` column holds | The provider's reference for the attached card. The client sends a one-time token (Stripe test-token style, such as `tok_visa` or `tok_chargeDeclined`); the add-card use case asks the provider to attach it and stores the returned reference with the brand, last 4 and expiry the provider reports | Store the token, brand, last 4 and expiry as the client sends them | Card details come from the provider, never from the client, as in a real integration, and test tokens let a demo choose outcomes. Each stored reference belongs to one attached card. Cost: adding a card calls the provider (the fake one for now) |
| D34 | Foreign key from `payment_methods.customer_id` to `customers` | `fk_payment_methods_customer`, with its index `ix_payment_methods_customer_id` | No foreign key, index only, with billing's check (D25) as the only guard | Defense in depth (schema decision 13): a bug or a manual fix can't leave a card with no customer. Customers are never deleted (schema decision 3), so the key never blocks a delete. Cost: payments' schema depends on a billing table, so moving payments to its own database means dropping the key, payments' adapter tests insert a customer row with SQL, and a test that empties `customers` must use `TRUNCATE ... CASCADE` |
| D35 | How expiry is stored | One `DATE` column, `expiry_month`, holding the first day of the month (`ck_payment_methods_expiry_first_of_month`); the entity converts it to and from `YearMonth` | Two `SMALLINT` columns, month and year | One column that Hibernate maps natively, and "cards expiring this month" is a single comparison. Cost: a day part that is always 1, guarded by a CHECK |
| D36 | Upper limit on expiry | The domain rejects an expiry more than 20 years after the current UTC month (`payment_method.expiry_too_far`) | A fixed limit (year 2099 or earlier) in the domain and a database CHECK | Real cards run 3 to 10 years, and a relative limit never goes stale. Without a limit, a year like 99999 reached the database and failed with a 500. Cost: the database can't express a rule relative to today, so it lives only in the domain |
| D37 | Uniqueness of the token | A unique index, `uq_payment_methods_token`, across all cards; a duplicate is a 409 `payment_method.duplicate` whose message doesn't quote the token | No uniqueness | With D33 a reference belongs to exactly one card, so a duplicate is a bug, and the index is a cheap last line of defense. Cost: one more index to update on every insert. Double submits of "add card" are still left to idempotency keys (stage 2), since each attach returns a new reference |

### 2026-12-18: Adding a payment method

| # | Decision | Chosen | Alternatives considered | Why, and what we gave up |
| --- | --- | --- | --- | --- |
| D38 | The provider call and the transaction | The provider is called with no transaction open; the card is then saved in a short one. Neither use case is `@Transactional` | One transaction around both | No pool connection waits on the provider, and a rollback couldn't undo the attach anyway. Cost: if the save fails, the provider keeps an unused reference (harmless, nothing was charged) |
| D39 | Shape of `PaymentsApi` | An interface in payments' top-level package returning its own record, `PaymentMethodDetails`; a use case in `payments/application` implements it | A concrete class returning the domain `PaymentMethod`, with `payments/domain` exposed | Billing never depends on payments' domain, and its tests use a hand-written fake. Cost: a mapping step, and the brand crosses the boundary as a string |
| D40 | The fake provider's test tokens | A fixed set: `tok_visa`, `tok_mastercard`, `tok_amex`; `tok_chargeDeclined` (attaches, charges are to be declined); `tok_cardDeclined` (refused). Anything else is `payment_method.token_unknown` | Accept any token, with only special ones behaving differently | Demos and tests are predictable, and a typo doesn't become a working card. Cost: a new behavior needs a new token in the code |
| D41 | HTTP status for a refused card | 400 with `payment_method.declined` | 402 Payment Required, as Stripe does | Consistent with D16: fix the request, and the `code` says why. Cost: the status alone doesn't separate a decline from bad input |
| D42 | Provider timeouts on attach | Left to the charge step; until then an unexpected provider failure is a 500 | A `tok_providerTimeout` token and a 503 `payment_provider.unavailable` now | The hard case is a charge that may or may not have happened, and it should shape the error. Cost: no timeout handling on attach yet |

### 2026-12-19: Subscription and invoice domain

| # | Decision | Chosen | Alternatives considered | Why, and what we gave up |
| --- | --- | --- | --- | --- |
| D43 | How subscriptions and invoices are split | Layered slices: domain, persistence, charging, subscribe, cancel, billing history (see the stage plan) | Vertical slices: subscribe to a free plan end to end first, then paid charging, then cancel | Matches how payment methods were built, and the schema is designed once with the whole state machine in view. Cost: the domain is written before the use cases that call it, and the first working endpoint arrives in slice 4 |
| D44 | A subscription's status at signup, and what a failed first charge leaves | INCOMPLETE first: the subscription and an open invoice are saved before the charge. Success → ACTIVE and the invoice PAID; decline → INCOMPLETE_EXPIRED and the invoice VOID; a timeout, or an error or crash before the outcome is applied, leaves INCOMPLETE and OPEN until reconciliation (D70) | Charge first and save only on success; save as ACTIVE and cancel on decline | The payment attempt is recorded against a saved invoice before the provider is called (the key crash edge case), and an unpaid subscription is never shown as ACTIVE. Cost: two more states, and failed signups stay in the data. An INCOMPLETE subscription must eventually become ACTIVE or expire; the job that does this is the first item of stage 2 (D70), and until then a subscription left this way stays INCOMPLETE |
| D45 | How billing periods are computed | Store the anchor (the signup instant) and a 1-based `periodNumber`. Period *k* runs from `anchor + (k−1) intervals` to `anchor + k intervals`, always computed from the anchor in UTC, never from the previous end. Moving to the next period increments the number. The current start and end are stored too | Store the anchor day of month and step from the current end, clamping to that day | One formula, and the JDK clamps month ends: Jan 31 → Feb 28/29 → Mar 31, and a yearly Feb 29 → Feb 28 → Feb 29. Stepping from the previous end would drift to the 28th for good. *k* is stored, not derived from dates, because clamping loses information (`ChronoUnit.MONTHS.between` Jan 31 and Feb 28 is 0). Start and end are stored because the renewal query filters on the end, which SQL can't compute with clamping. Cost: start and end duplicate what the anchor and *k* define, so only the domain may set them |
| D46 | Where a period starts and ends | At the exact signup instant, half-open `[start, end)`, every value an `Instant` | Periods aligned to UTC midnight, held as `LocalDate` | No partial first day, adjacent periods share a boundary, and a period is due when `end <= now`. UTC midnight isn't the customer's midnight anyway, and a 23:00 UTC signup would gain or lose most of a day. Cost: invoices show a time of day, and "periods ending today" is a range query |
| D47 | Invoice lifecycle | Created OPEN with all its lines, so it can't change from the start: OPEN → PAID or VOID | DRAFT → OPEN → PAID or VOID, with lines added while the invoice is a draft | Nothing in stage 1 waits in a draft state, and immutability comes from the structure, not from a rule to remember. Cost: no way to edit an invoice before it is issued; DRAFT can be added later by widening a CHECK constraint |
| D48 | Cancel at period end | A `cancelAtPeriodEnd` flag plus `canceledAt`; the status stays ACTIVE until the period ends, and undo clears the flag | A CANCELING status; a `cancelAt` instant | Stripe's model, and checks for a live subscription stay a status test. Cost: the status alone doesn't show a pending cancellation, and a cancellation can only be scheduled for the end of the current period |

### 2026-12-19: Subscription and invoice persistence

| # | Decision | Chosen | Alternatives considered | Why, and what we gave up |
| --- | --- | --- | --- | --- |
| D49 | How many live (INCOMPLETE or ACTIVE) subscriptions a customer may have | One per customer: a partial unique index on `customer_id` | One per customer and plan, as first designed; no constraint until idempotency keys | Plans are versioned, so a per-plan rule would let a customer hold "Pro" twice (old and new price), or Free and Team, and be billed for both. Switching is a plan change (stage 5), and loosening the rule later only drops the index. Cost: no add-ons or second product; until stage 5 a customer on Free cancels before taking Pro; a subscription stuck INCOMPLETE blocks a new one until stage 2 resolves it (D44) |
| D50 | What stops two invoices for one billing period | A unique index on `(subscription_id, period_start)` over invoices that aren't VOID | The same on `(subscription_id, period_number)`; unique including void invoices | At most one live invoice per period, and a voided one can be reissued. The start needs nothing new on `Invoice`, and stays unique even if a later plan change resets the anchor and restarts period numbers. Cost: the invoice doesn't say which period number it is |
| D51 | Invoice numbers | A `number` from a Postgres sequence, assigned through an `InvoiceNumbers` port before the invoice is created; a voided invoice keeps its number | A gapless counter row; no number yet | Real invoices need a readable number, and adding it later means backfilling. Cost: a rolled-back transaction leaves a gap, which some tax rules don't accept. A gapless counter would serialize every invoice creation on one row lock |
| D52 | Where the invoice total lives | Stored as `total_amount` and `currency` on `invoices`; lines hold amounts only. Loading checks that the total equals the sum of the lines | Computed from the lines by every query | History lists and revenue reports read one table, and a line can't have a different currency from its invoice. Cost: a CHECK can't express the sum rule, so only the domain and the load check guard it |
| D53 | How an invoice relates to its customer | `invoices.customer_id`, with a composite foreign key `(subscription_id, customer_id)` to `subscriptions (id, customer_id)` | A plain foreign key to `customers`; join through `subscriptions` | Billing history reads one indexed table, and the database guarantees the customer matches the subscription's. Cost: a redundant column, and an extra unique index on `subscriptions` as the key's target |

### 2026-12-19: Charging

| # | Decision | Chosen | Alternatives considered | Why, and what we gave up |
| --- | --- | --- | --- | --- |
| D54 | Payment attempt statuses | An attempt is saved as PENDING in its own transaction before the provider is called, then moves to SUCCEEDED, FAILED or UNKNOWN. UNKNOWN means the provider timed out (or failed unexpectedly), so the outcome is known to be unknown; a PENDING attempt left behind is still in flight, or the service crashed during the call | Three states, with a timeout leaving PENDING and an error code | Support can tell a timeout from a crash, and reconciliation can resend an UNKNOWN attempt as soon as it reaches it, while a PENDING one must be stale first because it may still be in flight. Reconciliation starts from INCOMPLETE subscriptions, not from these statuses (D70). Cost: one more state |
| D55 | The idempotency key sent to the provider | The attempt's ID. Resending an attempt, as reconciliation will do when an INCOMPLETE subscription's attempt is UNKNOWN or stale PENDING (D70), reuses its key, so the provider returns the first result instead of charging again. A dunning retry is a new attempt, and so deliberately a new charge | Invoice ID plus attempt number; the invoice ID alone | One attempt is one charge request, with no extra column. The invoice ID alone would make the provider return the old decline to every dunning retry. Cost: the key means nothing to someone reading the provider's dashboard |
| D56 | What stops two charges for one invoice | One partial unique index on `payment_attempts`: at most one attempt per invoice that is PENDING, UNKNOWN or SUCCEEDED. A second caller's insert fails before any provider call, with a 409; only FAILED attempts leave room for another | Separate indexes for unresolved and for succeeded attempts (the first version of this decision); lock the invoice row for the whole charge; check for an existing attempt in code first | The database guarantees it across app copies, and no transaction or lock is held during the provider call (D38). Separate indexes did not work: a new attempt is PENDING, so a paid invoice accepted it, the card would be charged again, and only saving the success would fail. A check in code would race. An unresolved attempt deliberately blocks new charges for its invoice until it is resolved, which is the "don't retry blindly" rule for timeouts. Cost: an attempt stuck in PENDING or UNKNOWN blocks its invoice until stage 2 reconciliation resolves it (until then only a manual fix unblocks it), and telling "in progress" from "already paid" takes a lookup after the refused insert |
| D57 | `payment_attempts.invoice_id` | A foreign key to billing's `invoices`, with its index, as D34 did for customers | An opaque reference with an index and no foreign key | A record of money moving can never point at a missing invoice. Cost: payments' schema leans further on billing's (the key is dropped if payments is ever extracted), and payments' adapter tests insert a customer, plan, card, subscription and invoice with SQL |
| D58 | How the fake provider decides a charge's outcome | By test card: the existing cards succeed, `tok_insufficientFunds` declines with a retryable `insufficient_funds`, `tok_chargeDeclined` declines with a final `card_declined`, and `tok_chargeTimeout` times out. Configurable random decline and timeout rates come in stage 2 with retries | Random rates now, as first designed; both now | Tests and demos are predictable, and stage 1 has no retries to recover from random failures. Cost: random failures wait a stage, and each new behavior needs a new test card |
| D59 | How `PaymentsApi.charge` reports the outcome | A `ChargeResult` value: the attempt ID, a status (SUCCEEDED, FAILED or UNKNOWN), and for FAILED the decline code and whether it may be retried. Exceptions remain for bad input and conflicts | Return on success; throw for a decline or an unknown outcome | Declines are routine, so they are values that billing switches on, not control flow by exceptions. Cost: a caller has to check the status; nothing forces it |

### 2026-12-20: Subscribe

| # | Decision | Chosen | Alternatives considered | Why, and what we gave up |
| --- | --- | --- | --- | --- |
| D60 | What `POST /v1/subscriptions` returns when the first charge doesn't succeed | Success → 201 with the ACTIVE subscription. Decline → 400 `payment.declined` with the decline code. Unknown outcome → 202 with the INCOMPLETE subscription and its `Location` | 201 every time, with the outcome in the status field (as Stripe does); 402 for a decline and 202 for unknown | A client can't mistake a declined signup for a successful one, and 400 matches a refused card (D41). Cost: an error response that still leaves records behind (the expired subscription and void invoice), and two response shapes |
| D61 | Whether a subscription to a free plan needs a card | Yes: every subscription has one for now. A $0 invoice is still paid without calling the provider (schema decision 10) | Optional for $0 plans, dropping `NOT NULL` from `payment_method_id` | No schema change, one code path, and upgrading needs no card step. Loosening later only drops the constraint, while tightening it after free subscriptions exist without cards would not be safe. Cost: Acme's Free signups must enter a card, which real products usually avoid |

### 2026-12-20: Cancel

| # | Decision | Chosen | Alternatives considered | Why, and what we gave up |
| --- | --- | --- | --- | --- |
| D62 | The unused time after an immediate cancel | No refund: access ends now and the rest of the paid period is forfeited. Clients steer users to canceling at period end | Refund the unused days to the card; keep them as credit for future invoices | No refund call to the provider with its own failures, and no proration rule yet. Cost: canceling on day 2 still pays for the whole period; refunds or proration would be their own feature |
| D63 | Canceling an INCOMPLETE subscription | Refused with 409 `subscription.not_active` | Cancel it and void the open invoice | The first charge timed out, so the money may have moved; voiding now could leave a paid charge against a void invoice. Cost: until stage 2 reconciliation resolves it, the customer can neither cancel nor subscribe again (D49) |
| D64 | The cancel endpoints | `POST .../cancel` with a required `when` of `NOW` or `PERIOD_END`, and `POST .../undo-cancel` | A Stripe-style `PATCH` of `cancelAtPeriodEnd`, with `cancel` for now only | Action endpoints, matching archive and change-price, and no default for `when` because `NOW` forfeits paid time (D62). Cost: three operations spread over two URLs and a body field |
| D65 | A scheduled cancellation whose period has ended, before the job exists | The stored status stays ACTIVE until the stage 2 job cancels it; undo is already refused after the end | Report CANCELED on read without storing it; a small scheduled job now | One truth in the database and the API, and no half-built job ahead of renewals. Cost: a stage 1 limit, where reads show ACTIVE past the end and the customer can't subscribe again |

### 2026-12-20: Billing history

| # | Decision | Chosen | Alternatives considered | Why, and what we gave up |
| --- | --- | --- | --- | --- |
| D66 | How the API shows an invoice number | A string such as `INV-000123`: a fixed prefix and at least 6 digits, formatted by the server from the stored integer (D51) | The plain integer, formatted by each client | Customers see the same number on every client, and the format can change without changing the field's type. Cost: the format is part of the API contract, and sorting the strings as text breaks once numbers outgrow the padding |
| D67 | How the invoice detail gets its payment attempts | Billing serves the endpoint, loads the invoice and asks `PaymentsApi` for its attempts. The provider's reference stays inside payments | Payments serves `/v1/invoices/{id}/payment-attempts` itself | Follows the one-way dependency (D25): billing can report an unknown invoice as 404, which payments can't check, and a client makes one call. Cost: two separate reads, so an attempt finishing in between can show a status that doesn't match the invoice's |
| D68 | The order of a customer's invoices | Newest first (ID descending); `startingAfter` continues toward older invoices | Oldest first, as the plan list is (D14) | History is read from the latest bill back, so the first page is the useful one, and the `(customer_id, id)` index serves both directions. Cost: the opposite order from the plan list |

### 2026-12-29: Unusable provider answers

| # | Decision | Chosen | Alternatives considered | Why, and what we gave up |
| --- | --- | --- | --- | --- |
| D69 | A provider answer that can't be stored as it is | A decline stays FAILED: a code over 50 characters is shortened, and a missing one becomes `unspecified`. A success with a missing or overlong reference, or no outcome at all, becomes UNKNOWN. `ChargeCard` repairs the decline code in one place; `PaymentAttempt` enforces the limits | Mark every unusable answer UNKNOWN; reject it and leave the attempt PENDING (the behavior before this) | A decline means no money moved, so the customer hears so and can try another card, while a success we can't trace may have moved money and must block another charge (D56). Cost: the end of a long code is only in the log, and a charge that did succeed blocks its invoice until stage 2 reconciliation resolves it |

### 2026-12-31: Code review of subscribe and cancel

| # | Decision | Chosen | Alternatives considered | Why, and what we gave up |
| --- | --- | --- | --- | --- |
| D70 | Where stage 2 reconciliation starts | From INCOMPLETE subscriptions older than a few minutes, then by the invoice's attempts. None, or only FAILED: expire the subscription and void the invoice. SUCCEEDED: activate it and mark the invoice paid. UNKNOWN or stale PENDING: resend with the same key (D55), then apply the result; if it is still unknown, the next run tries again. Built first in stage 2, before renewals | Start from UNKNOWN and stale PENDING attempts, as first planned; handle each failure inside the subscribe request with retries and cleanup | An error or crash can also strike before an attempt is recorded, or after it SUCCEEDED but before activation. A scan of unresolved attempts misses both, leaving the customer blocked (D49) or charged with no subscription. Code in the request can't survive a crash, so the job is needed anyway. Cost: until the job runs, the customer may see a 500 and can neither subscribe nor cancel. A request that stalls past the age limit before recording its attempt could still charge a voided invoice, so the limit must be well above the longest request. Renewal charges belong to ACTIVE subscriptions, so the renewal job must resolve its own unknown outcomes |
| D71 | A signup that races with an archive or price change | Accepted: the signup keeps the plan and price the customer saw, even if the plan is archived before the subscription is saved. No lock | Reload the plan with `SELECT ... FOR SHARE` when saving, and refuse if it is archived | The customer pays the price they agreed to, and existing subscribers keep archived plans anyway. Cost: "an archived plan takes no new signups" is checked when the request starts, not guaranteed, so a subscription can be created just after its plan was archived |
| D72 | Canceling at period end after the period has ended | Allowed while the subscription is ACTIVE; the stage 2 job then cancels it instead of renewing | Refuse with 409 `subscription.period_ended`, as undo does | The customer wants to leave, and refusing could mean charging them for another period only because the job hadn't run yet. Cost: such a cancellation can't be undone, because undo is refused after the period end (D65), and the response shows a period end in the past |

Open questions for D70, to settle when the reconciliation job is planned:

- A resend that keeps returning an unusable reference (D69) never resolves. Flag it for manual handling after a
  set number of tries?
- Should the job start from old OPEN invoices instead of INCOMPLETE subscriptions? Signups and renewals both have an
  invoice, so one job could recover both. A FAILED attempt would then mean different things: expire a signup, but
  leave a renewal to dunning.
