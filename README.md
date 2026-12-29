# Billing Service

A subscription billing backend, like a small Stripe Billing: plans, customers, payment methods,
subscriptions, invoices and payments. It focuses on the parts of billing that are easy to get wrong:
charging twice, rounding money, month-end renewals, and payment providers that time out.

**Status:** Stage 1 (core) is complete. Stage 2 (renewals, retries and concurrency) is next.

**Design:** [docs/DESIGN.md](docs/DESIGN.md) covers the edge cases, the schema, and a log of every design
decision with the options considered and what each one costs.

## What works today

- **Plans** have a fixed price. A price change archives the old plan and creates a new one in one transaction.
- **Subscriptions** follow a state machine. They can be canceled now or at the end of the period, and a
  scheduled cancellation can be undone.
- **Billing periods** are computed from the signup date, so for a January 31 signup the first period ends on
  February 28 and the second on March 31.
- **Charges** go through a payment provider interface. The attempt is saved before the provider is called, so a
  crash or a timeout never loses track of a charge.
- **No double charges:** a database index allows at most one attempt per invoice that has taken money or might have.
- **Errors** follow RFC 9457 (Problem Details), each with a stable `code`.

The payment provider is a fake that succeeds, declines or times out depending on the card token. No real card
data is ever handled.

## Tech stack

Java 21 · Spring Boot · PostgreSQL · Liquibase · JPA/Hibernate · Testcontainers · Docker Compose

## Run locally

Requires Java 21 and Docker.

```
docker compose up -d
./mvnw spring-boot:run
```

Health check: http://localhost:8080/actuator/health

## Try it

With the app running (needs `curl` and `jq`):

```
bash docs/demo.sh all       # every scenario
bash docs/demo.sh timeout   # or just one
```

| Scenario | Shows |
| --- | --- |
| `happy` | Subscribe, get charged, see the paid invoice |
| `decline` | A declined card: no active subscription, invoice voided |
| `funds` | Insufficient funds, marked as retryable |
| `timeout` | The provider times out: the result stays unknown and nothing is charged twice |
| `cancel-period-end` | Schedule a cancellation, then undo it |
| `cancel-now` | Cancel immediately |
| `history` | Two invoices after a decline and a retry, newest first, with pagination |
| `bad-input` | Validation errors, duplicates, and another customer's card |

## API

| Method | Path | Does |
| --- | --- | --- |
| POST | `/v1/customers` | Create a customer |
| GET | `/v1/customers/{id}` | Get a customer |
| POST | `/v1/customers/{id}/payment-methods` | Attach a card token |
| GET | `/v1/customers/{id}/invoices` | List a customer's invoices |
| POST, GET | `/v1/plans` | Create a plan, list plans |
| GET | `/v1/plans/{id}` | Get a plan |
| POST | `/v1/plans/{id}/archive` | Archive a plan |
| POST | `/v1/plans/{id}/change-price` | Replace a plan with one at a new price |
| POST | `/v1/subscriptions` | Subscribe and charge the first invoice |
| GET | `/v1/subscriptions/{id}` | Get a subscription |
| POST | `/v1/subscriptions/{id}/cancel` | Cancel now or at the end of the period |
| POST | `/v1/subscriptions/{id}/undo-cancel` | Undo a scheduled cancellation |
| GET | `/v1/invoices/{id}` | Invoice detail with lines and payment attempts |

## Architecture

A modular monolith with hexagonal modules:

- `billing`: plans, customers, subscriptions, invoices
- `payments`: payment methods, payment attempts, payment provider
- `notifications`: event consumer and email stub (planned for stage 3)

Domain logic has no framework code. Modules use only each other's public API, and a Spring Modulith test
fails the build if that rule is broken.

## Run tests

```
./mvnw test
```

Integration tests start a real PostgreSQL in Docker with Testcontainers.

## Roadmap

1. **Core (done):** plans, customers, subscriptions, invoices, charging through a fake provider
2. **Reliability (next):** renewals, retries and dunning, idempotency keys, concurrency safety
3. **Events:** outbox pattern, Kafka, notifications as a separate service, Redis cache
4. **Production:** CI with GitHub Actions, AWS deployment, metrics and tracing
5. **Extras:** proration, revenue report, AI "explain my bill"