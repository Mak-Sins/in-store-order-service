# Proposal

## Why

The food-ordering platform needs an independently deployable processor for in-store orders. It must accept only the shared version 1 `IN_STORE` contract and persist orders safely so Router retries cannot create duplicates or change an order already stored.

## What Changes

- Add a Java 21/Spring Boot service with `POST /api/v1/orders` for valid version 1 `IN_STORE` orders.
- Validate the shared platform contract and reject `ONLINE` orders, malformed requests, and invalid contract data before persistence.
- Persist accepted orders transactionally to the isolated `in_store_orders` PostgreSQL database using the `in_store_service` role.
- Provide deterministic idempotency for equivalent JSON replays, conflicts for changed content, and safe handling of concurrent duplicate requests.
- Add PostgreSQL-backed tests, readiness reporting, a non-root Java 21 container image, and service run instructions.

This change is limited to the In-Store Order Service; it does not add RabbitMQ consumption, Router behavior, fulfillment, pricing, or payment.

## Capabilities

### New Capabilities
- `in-store-order-processing`: Validate and durably persist in-store orders with deterministic idempotency behavior.

### Modified Capabilities

None.

## Impact

The implementation belongs in this repository and consumes the canonical version 1 schema and fixtures from the sibling `food-ordering-platform` repository. The Router will call the service's HTTP endpoint. The service connects only to `in_store_orders` with the `in_store_service` credentials and does not access the Online Order Service database.
