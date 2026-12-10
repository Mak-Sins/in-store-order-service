# Spec Delta

## Purpose

Defines how the In-Store Order Service validates and durably persists in-store orders submitted by the Router, including safe handling of retries and concurrent duplicate requests.

## ADDED Requirements

### Requirement: Service accepts only valid version 1 in-store orders
The service MUST expose `POST /api/v1/orders` and accept requests that conform to the platform-owned version 1 order contract with `orderType` set to `IN_STORE`.

#### Scenario: Valid in-store order is accepted
- **WHEN** the service receives a new valid version 1 `IN_STORE` order
- **THEN** it persists the order and returns `201 Created` only after the persistence transaction commits

#### Scenario: Online order is sent to the in-store service
- **WHEN** the service receives an otherwise valid order whose `orderType` is `ONLINE`
- **THEN** it returns `400 Bad Request` and does not persist the order

### Requirement: Invalid orders are rejected before persistence
The service MUST reject malformed JSON, unsupported schema versions, and orders that fail the shared version 1 contract with a non-retryable `4xx` response and no database write.

#### Scenario: Invalid contract fixture is submitted
- **WHEN** the service receives an order represented by an invalid platform contract fixture
- **THEN** it returns a non-retryable `4xx` response and creates no order row

#### Scenario: Unsupported schema version is submitted
- **WHEN** the service receives a syntactically valid order with an unsupported `schemaVersion`
- **THEN** it returns a non-retryable `4xx` response and creates no order row

#### Scenario: Malformed JSON is submitted
- **WHEN** the request body is not valid JSON
- **THEN** it returns a non-retryable `4xx` response and creates no order row

### Requirement: Equivalent order replays are idempotent
The service MUST treat requests with the same `orderId` and equivalent JSON content as one order, ignoring object-key order and insignificant whitespace while considering payload values and array order.

#### Scenario: Equivalent order is submitted again
- **WHEN** an order is submitted with an existing `orderId` and equivalent content whose key order or insignificant whitespace differs
- **THEN** the service creates no additional row and returns `200 OK`

### Requirement: Conflicting order ID reuse is rejected
The service MUST reject reuse of an existing `orderId` when the submitted order content is not equivalent to the stored content.

#### Scenario: Existing order ID is reused with different content
- **WHEN** an order is submitted with an existing `orderId` and different payload content
- **THEN** the service creates no additional row and returns `409 Conflict`

### Requirement: Concurrent duplicate requests preserve idempotency
The service MUST safely resolve concurrent submissions with the same `orderId` so that only one order is stored and duplicate requests receive the result appropriate to their content.

#### Scenario: Equivalent duplicate requests arrive concurrently
- **WHEN** multiple equivalent requests with the same unused `orderId` arrive concurrently
- **THEN** exactly one order is stored, one request returns `201 Created`, the others return `200 OK`, and none returns a server error

#### Scenario: Conflicting requests arrive concurrently
- **WHEN** concurrent requests use the same unused `orderId` with different payload content
- **THEN** exactly one order is stored, the request matching the stored content succeeds, and the conflicting request returns `409 Conflict` without a server error

### Requirement: Readiness reflects order persistence availability
The service MUST expose a readiness endpoint that reports ready only when it can accept requests and persist orders to its PostgreSQL database.

#### Scenario: Database is unavailable
- **WHEN** the service cannot connect to its PostgreSQL database
- **THEN** its readiness endpoint reports not ready
