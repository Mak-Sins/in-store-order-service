# Spec Delta

## Purpose

Provides an opt-in zero-index persistence mode for measuring In-Store Order Service database performance without changing its order and delivery-outbox behavior.

## ADDED Requirements

### Requirement: Benchmark persistence schema has no application-table indexes
The benchmark persistence mode MUST store orders and delivery-outbox entries without application-table indexes, including indexes created by primary-key or unique constraints.

#### Scenario: Initialize the benchmark schema
- **WHEN** the service initializes its benchmark database schema
- **THEN** its order and delivery-outbox application tables have no indexes

### Requirement: Order replay behavior is preserved without indexes
The benchmark persistence mode MUST preserve the existing order submission result for new orders, equivalent replays, and conflicting reuse of an order ID.

#### Scenario: Submit equivalent order content again
- **WHEN** an order with an existing `orderId` and equivalent content is submitted
- **THEN** the service returns the equivalent-replay result and stores no additional order

#### Scenario: Reuse an order ID with different content
- **WHEN** an order with an existing `orderId` and different content is submitted
- **THEN** the service returns the existing conflict response and stores no additional order

### Requirement: Concurrent duplicate submissions remain safe
The benchmark persistence mode MUST preserve order idempotency when requests with the same `orderId` arrive concurrently.

#### Scenario: Concurrent equivalent submissions
- **WHEN** multiple equivalent requests with the same previously unused `orderId` are submitted concurrently
- **THEN** exactly one order is stored, one request receives the created result, and the others receive the equivalent-replay result without a server error

#### Scenario: Concurrent conflicting submissions
- **WHEN** requests with the same previously unused `orderId` but different content are submitted concurrently
- **THEN** exactly one order is stored, the conflicting request receives the existing conflict response, and neither request fails with a server error

### Requirement: Delivery outbox behavior is preserved without indexes
The benchmark persistence mode MUST preserve the existing transactional and idempotent delivery-outbox behavior for delivery orders.

#### Scenario: Retry delivery-order submission
- **WHEN** a delivery order is submitted again after its order and outbox entry have been stored
- **THEN** no duplicate order or delivery-outbox entry is stored

### Requirement: Normal persistence remains the default
The no-index persistence mode MUST require explicit opt-in and MUST NOT change the normal indexed schema or persistence behavior.

#### Scenario: Start without benchmark opt-in
- **WHEN** the service starts without the no-index benchmark configuration
- **THEN** it uses the normal indexed schema and persistence behavior
