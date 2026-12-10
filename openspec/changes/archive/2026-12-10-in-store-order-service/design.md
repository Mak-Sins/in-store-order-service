# Design

## Context

The In-Store Order Service repository has no runtime code. The platform repository owns the version 1 order schema, valid/invalid fixtures, and the isolated `in_store_orders` database with the `in_store_service` role. The Online Order Service provides an independently deployed implementation of the same order contract and persistence behavior; this service accepts only `IN_STORE` orders.

## Goals / Non-Goals

**Goals:**

- Build and deploy the service independently with Java 21 and Spring Boot.
- Persist only valid in-store orders to the service-owned PostgreSQL database.
- Make replay behavior deterministic, including concurrent submissions.
- Reuse the platform contract and fixtures without copying them into this repository.
- Package a non-root container image and document local execution.

**Non-Goals:**

- Consume RabbitMQ messages; the Router owns broker consumption and HTTP dispatch.
- Add the Router, generator, platform Compose application entries, order-status endpoints, or business functions such as pricing, payment, and fulfillment.
- Share database tables or credentials with the Online Order Service.
- Add Redis, Prometheus/Grafana, or graceful-shutdown behavior.

## Decisions

### Spring Boot application and build

Use Java 21, Spring Boot 4.2, Spring MVC, Actuator, Jackson, Maven, and the Maven Wrapper, matching the existing Online Order Service stack. Keep the application and its build independently versioned in this repository.

### Contract validation

Validate JSON syntax, required version 1 fields and types, UUID `orderId`, RFC 3339 `submittedAt`, a non-empty `items` array with non-empty product IDs and positive integer quantities, and `orderType == IN_STORE`. Reject `ONLINE` orders before persistence. Preserve the platform schema's permissive treatment of additional properties. Contract compatibility tests read the canonical schema and fixtures from the sibling `food-ordering-platform` checkout, using the documented `FOOD_ORDERING_PLATFORM_DIR` override and failing clearly if the files are unavailable.

### Persistence and migrations

Use PostgreSQL, Flyway, and JDBC. Create an `orders` table in the isolated `in_store_orders` database with UUID `order_id`, `order_type`, `submitted_at`, the complete JSON payload as JSONB, its SHA-256 hash, and a creation timestamp. Enforce a named unique constraint on `order_id`. Configure the service with `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, and `SPRING_DATASOURCE_PASSWORD`, mapped to the platform's `in_store_orders` database and `in_store_service` role.

### Canonical payload equivalence and transaction handling

Hash the complete parsed request using compact canonical JSON: recursively sort object keys, preserve array order and scalar values, encode as UTF-8, and compute SHA-256. Store the hash with the JSONB payload. Within a transaction, an existing matching hash returns `200 OK`; a different hash returns `409 Conflict`. If a concurrent insert fails with SQLSTATE `23505` for the named `order_id` constraint, let that transaction roll back before loading the winning row in a fresh transaction. Compare hashes there and return the equivalent replay or conflict result. Do not convert unrelated database errors into successful responses.

### Readiness and container

Expose `/actuator/health/readiness` and include PostgreSQL availability in the readiness result. Use a multi-stage Java 21 Docker build and runtime image, run as a non-root user, and exclude credentials and local environment files from the build context. Keep orchestration health checks in the platform repository.

### Test strategy

Use unit tests for validation and canonicalization, PostgreSQL Testcontainers integration tests for migration and persistence behavior, and contract compatibility tests against the platform schema and fixtures. Verify the container on the platform network using the `in_store_orders` database and `in_store_service` credentials.

## Risks / Trade-offs

- **Separate service repositories can drift in contract behavior** -> Run compatibility tests against the platform-owned schema and fixtures.
- **A uniqueness error leaves its transaction unusable** -> Resolve only the named `order_id` violation after rollback and query the winner in a fresh transaction.
- **A local PostgreSQL container does not provide production availability guarantees** -> Keep database ownership isolated and treat deployment topology and capacity as later operational decisions.

## Migration Plan

This is a new service with no existing order data. Apply the Flyway migration when the service starts against its isolated database. Roll back by stopping or replacing the service image; do not automatically drop the orders table or stored data.
