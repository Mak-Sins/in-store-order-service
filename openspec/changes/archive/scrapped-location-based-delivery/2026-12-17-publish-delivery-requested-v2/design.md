# Design

## Context

In-Store Order Service validates V1/V2 requests and commits orders with transactional delivery outbox rows in PostgreSQL. V2 pickup orders do not create delivery events; the current publisher sends V1 events. See `proposal.md` and `specs/in-store-order-processing/spec.md`.

## Goals / Non-Goals

**Goals:**
- Keep pickup orders independent from delivery dispatch.
- Publish V2 events atomically for V3 deliveries and preserve order idempotency.
- Keep V1 orders and V2 pickup behavior unchanged.

**Non-Goals:**
- Changing the order endpoint or persistence guarantees.
- Deriving a simulated destination from the physical address or retaining a V2 delivery path after cutover.

## Decisions

- Extend the existing validation with V3 fulfillment rules. Require address and allowed `simulatedLocation` for DELIVERY; allow PICKUP without either field. Reject V2 DELIVERY after cutover because it lacks a simulated destination, while continuing to accept V2 PICKUP.
- Create an event only for V3 DELIVERY, in the same transaction as the order. The V2 envelope carries the unchanged physical address and simulated location; its stable event ID uses a V2-specific namespace so it cannot be confused with a prior V1 event.
- Publish the event to `delivery.requested.v2`, retaining persistent messages, publisher confirmation, mandatory returns, and the current outbox retry behavior.
- Keep V1 and V2 pickup submissions on their existing paths. The new event path is restricted to V3 deliveries, so pickup cannot accidentally reserve a courier.

## Risks / Trade-offs

- [Risk] A V2 delivery client receives a non-retryable response after cutover → Make the requirement explicit and update clients to submit V3 for delivery.
- [Risk] A pickup is accidentally assigned a simulated destination → Reject or ignore delivery-only fields according to the V3 schema and test that pickup creates no outbox event.
- [Risk] V1 outbox messages remain during route change → Drain the V1 outbox and broker queue before switching the publisher and Delivery consumer.

## Migration Plan

Drain existing V1 outbox rows and broker messages while the V1 Delivery consumer is still active. Deploy the V2 Delivery consumer and publisher route, then enable V3 generation. On rollback, stop V3 generation, drain V2 messages, and restore the old route only after Delivery is ready to consume V1 again.
