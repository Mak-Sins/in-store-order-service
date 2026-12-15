# Proposal

## Why

In-Store Order Service currently accepts V1/V2 orders and creates location-free `DeliveryRequested` V1 events for V2 deliveries. The new simulation needs V3 delivery destinations while retaining in-store pickup behavior.

## What Changes

- Accept valid V3 in-store deliveries with a supported `simulatedLocation`, and V3 pickups without one.
- Reject V2 delivery submissions after cutover because they have no simulated destination; preserve existing V1 behavior and V2 pickup support.
- Create a stable, idempotent `DeliveryRequested` V2 outbox event for V3 deliveries only, and publish it on the V2 routing key.
- Drain existing V1 outbox messages before switching the consumer topology to V2.

## Capabilities

### New Capabilities

- `in-store-order-processing`: validate and persist in-store orders and publish delivery requests for eligible delivery fulfillment.

### Modified Capabilities

None.

## Impact

Order validation, transactional outbox creation/publication, RabbitMQ routing configuration, and contract/persistence tests. Pickup orders continue to create no delivery request.
