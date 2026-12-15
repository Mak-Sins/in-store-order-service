# Tasks

## 1. V3 Fulfillment Validation

- [ ] 1.1 Accept V3 DELIVERY/PICKUP rules, reject V2 DELIVERY after cutover, and retain V1 plus V2 PICKUP behavior; add controller/persistence tests for valid and invalid destinations and pickup without delivery fields.

## 2. Versioned Transactional Outbox

- [ ] 2.1 Create a stable `DeliveryRequested` V2 event only for V3 DELIVERY orders and publish it on `delivery.requested.v2`; add tests for atomic persistence, replay idempotency, pickup with no event, and broker confirmation.
