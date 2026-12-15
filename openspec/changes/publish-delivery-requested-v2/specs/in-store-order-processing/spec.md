# Spec Delta

## Purpose

Validates and persists in-store orders while creating delivery requests only for delivery fulfillment that has a valid simulated destination.

## ADDED Requirements

### Requirement: In-store service validates supported fulfillment versions
The service MUST accept valid legacy version 1 orders, version 2 in-store orders, and version 3 in-store orders while enforcing each version's fulfillment and destination rules.

#### Scenario: Version 3 in-store delivery is accepted
- **WHEN** a valid version 3 IN_STORE DELIVERY order contains a supported address and `simulatedLocation` from 1, 2, or 4 through 8
- **THEN** the service persists the order and returns success after commit

#### Scenario: Version 3 in-store pickup omits delivery-only fields
- **WHEN** a valid version 3 IN_STORE PICKUP order has no delivery address or `simulatedLocation`
- **THEN** the service persists the order and creates no delivery request

#### Scenario: Version 2 in-store pickup remains supported
- **WHEN** a valid version 2 IN_STORE PICKUP order is submitted
- **THEN** the service persists it and creates no delivery request

#### Scenario: Version 2 in-store delivery is rejected after cutover
- **WHEN** a version 2 IN_STORE DELIVERY order without `simulatedLocation` is submitted
- **THEN** the service returns a non-retryable `4xx` response and does not persist the order

#### Scenario: Invalid V3 destination is rejected
- **WHEN** a version 3 delivery order omits the destination, uses a non-integer or a value outside 1 through 8, or targets location 3
- **THEN** the service returns a non-retryable `4xx` response and does not persist the order

### Requirement: In-store deliveries publish version 2 delivery events transactionally
The service MUST create exactly one version 2 `DeliveryRequested` outbox event for each accepted version 3 DELIVERY order in the same persistence transaction as its order.

#### Scenario: New delivery creates a version 2 event
- **WHEN** a new valid version 3 IN_STORE DELIVERY order is committed
- **THEN** exactly one outbox event is committed with the same `orderId`, a stable UUID `eventId`, `eventVersion` 2, the address, and `simulatedLocation`

#### Scenario: Equivalent delivery replay does not duplicate its event
- **WHEN** an equivalent version 3 delivery is submitted again with the same `orderId`
- **THEN** the service creates no second order or outbox event and retains the original event identity

#### Scenario: Pickup does not create a delivery event
- **WHEN** a valid in-store PICKUP order is committed
- **THEN** the service creates no `DeliveryRequested` outbox event

#### Scenario: Version 2 event is published on its versioned route
- **WHEN** a pending version 2 delivery event is published successfully
- **THEN** the service publishes it with the `delivery.requested.v2` routing key and marks the outbox row published only after broker confirmation
