# Proposal

## Why

Recent in-store order summaries omit the delivery city even though versioned delivery orders may contain it under `deliveryAddress.city`. Exposing the available city lets the local dashboard show location context while keeping pickup and legacy orders compatible.

## What Changes

- Add an optional `city` field to the recent in-store order summary response.
- Populate it from a persisted delivery address when a non-empty city is available; leave it absent for pickup, legacy, or address-less orders.
- Preserve the existing endpoint's ordering, result limit, read-only behavior, and payload privacy.

## Capabilities

### New Capabilities
- `in-store-order-processing`: Include available delivery city in recent in-store order summaries.

### Modified Capabilities

None.

## Impact

Updates the recent-order projection and response DTO in the In-Store Order Service, with focused controller and persistence-query tests. No order write path, database schema, or public order-submission contract changes. The dashboard UI change depends on this response field being available.
