# Proposal

## Why

The In-Store Order Service's order idempotency and concurrent duplicate handling rely on a database uniqueness constraint, and its delivery outbox uses primary-key, unique, foreign-key, and secondary indexes. A zero-index benchmark mode is needed to measure indexed versus unindexed persistence while keeping the existing request and replay behavior meaningful.

## What Changes

- Add an opt-in benchmark persistence mode with a fresh schema containing no indexes, including indexes created by primary-key or unique constraints.
- Replace index-dependent conflict handling in that mode with transaction-safe application logic that preserves order idempotency, conflict responses, and delivery-outbox behavior under concurrent requests.
- Keep the normal profile and its schema and behavior unchanged.

## Capabilities

### New Capabilities
- `index-free-order-persistence`: a benchmark-only, zero-index persistence mode that preserves the In-Store Order Service's externally visible order and outbox semantics.

### Modified Capabilities
None.

## Impact

The order and outbox migrations, `OrderSubmissionService`, and persistence integration tests. The no-index profile is intended only for the disposable benchmark database and is not a production schema or deployment mode.
