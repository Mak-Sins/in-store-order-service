# Spec Delta

## Purpose

This capability lets the local operations dashboard inspect recent persisted in-store orders through bounded summaries without exposing complete order payloads or changing order state.

## ADDED Requirements

### Requirement: Service exposes bounded recent in-store order summaries
The service MUST expose a read-only `GET /api/v1/orders/recent` endpoint that returns a JSON array of at most 30 persisted in-store order summaries.

#### Scenario: Recent orders are requested
- **WHEN** a client requests recent in-store orders
- **THEN** the service returns orders ordered by `submittedAt` descending and `orderId` ascending as a deterministic tie-breaker

#### Scenario: Summary contains only dashboard fields
- **WHEN** the service returns a recent-order summary
- **THEN** each item contains only `orderId`, `orderType`, `submittedAt`, `productIds`, and `fulfillmentType` when present, and does not expose the submitted payload or its hash

#### Scenario: Product IDs retain item order
- **WHEN** a stored order contains multiple items
- **THEN** the summary lists their product IDs in the same order as the stored items

#### Scenario: Version 1 order has no fulfillment type
- **WHEN** a stored version 1 order has no `fulfillmentType`
- **THEN** the summary omits that field

#### Scenario: Version 2 order has a fulfillment type
- **WHEN** a stored version 2 order has a `fulfillmentType`
- **THEN** the summary includes its stored value

#### Scenario: Recent-order request is read-only
- **WHEN** a client requests recent orders
- **THEN** the service does not modify orders or create or update delivery-outbox records

### Requirement: Recent-order endpoint remains local-development-only
The endpoint MUST be documented as temporary and local-development-only, and MUST NOT be exposed through a publicly bound host interface.

#### Scenario: Endpoint is published by the local platform
- **WHEN** the platform Compose configuration publishes the In-Store Order Service port
- **THEN** the host binding is restricted to loopback
