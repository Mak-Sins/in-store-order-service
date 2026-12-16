# Design

## Context

See `proposal.md` for motivation and `specs/in-store-order-processing/spec.md` for the behavior contract. The service uses Spring MVC, `JdbcTemplate`, and Flyway. Its controller currently handles submissions only, and the `orders` table stores order metadata alongside the complete order as JSONB. The request validator accepts in-store schema versions 1 and 2; version 2 delivery orders can also create a `delivery_outbox` record. The platform Compose file publishes the service on `127.0.0.1:8082`.

## Goals / Non-Goals

**Goals:**

- Return a bounded, deterministic summary without selecting or serializing the complete stored payload.
- Keep the read path independent of submission idempotency, outbox publishing, and persistence metrics.
- Preserve compatibility with persisted version 1 and version 2 in-store orders.
- Keep the endpoint local-development-only through the existing loopback binding.

**Non-Goals:**

- Add order mutation, status tracking, filtering, or pagination.
- Change order submission behavior, delivery-outbox behavior, Compose bindings, or database credentials.
- Create a production or publicly hosted API for recent orders.

## Decisions

- **Add a dedicated query service and response record.** Keep `OrderController` responsible for routing and delegate the GET operation to a focused read service rather than mixing reads into `OrderSubmissionService`. This avoids coupling dashboard reads to submission idempotency and persistence metrics.
- **Project summary fields from PostgreSQL.** Select the indexed order columns and extract `productId` values and optional `fulfillmentType` from JSONB. Use item ordinality to retain product order. Do not fetch `payload` or `payload_sha256`; omit a null fulfillment type from the JSON response.
- **Bound and order the query in PostgreSQL.** Use `ORDER BY submitted_at DESC, order_id ASC LIMIT 30` and add a Flyway B-tree index on `(submitted_at DESC, order_id ASC)`. This bounds work and aligns the index with the endpoint's ordering; relying on an in-memory sort would require reading more rows.
- **Keep the query separate from outbox processing.** Mark the query transaction read-only and do not call the submission service. In particular, reading a version 2 delivery order must not create or update its delivery-outbox record.
- **Keep the endpoint temporary and local.** Document it as temporary/local-development-only in the service README. The platform Compose file already publishes host port 8082 on loopback, so no Compose change is needed. Update the README's existing version note to reflect the validator's current version 1 and 2 support.
- **Test at controller and persistence boundaries.** Use controller tests to verify the response projection and that the submission service is not invoked. Use PostgreSQL integration tests for timestamp ordering, deterministic ties, the 30-row limit, product-ID projection, version 1 omission and version 2 fulfillment values, and unchanged orders/outbox state. Verify the index in `OrderSchemaMigrationTests`.

## Risks / Trade-offs

- **[Risk] An unbounded or mismatched query can become expensive as order history grows** → Apply the limit in SQL and add the matching ordering index.
- **[Risk] Returning complete JSONB could disclose order details not needed by the dashboard** → Project only required values in SQL and assert that payload and hash fields are absent from responses.
- **[Risk] Version 1 rows lack `fulfillmentType`, while version 2 rows include it** → Omit the field when absent and cover both versions in integration tests.
- **[Risk] A temporary endpoint could be mistaken for a supported public API** → Document its local-only purpose and retain the existing loopback host binding.

## Migration Plan

Apply an additive Flyway migration that creates the recent-order index; no data backfill is required. Deploying the code and migration is backward-compatible with existing rows. To retire the dashboard, remove the endpoint, query service, and README notice; handle the index only through the repository's normal migration policy.
