# Design

## Context

See `proposal.md` for motivation and `specs/index-free-order-persistence/spec.md` for the behavior contract. The normal order schema uses a unique constraint on `orders.order_id`; submission relies on the resulting duplicate-key error to resolve concurrent requests. The delivery outbox also uses primary-key, unique, foreign-key, and partial-index constraints, and writes use `ON CONFLICT`.

## Goals / Non-Goals

**Goals:**
- Offer an explicitly selected persistence mode and schema with no indexes on the order and outbox application tables.
- Preserve new-order, equivalent-replay, conflict, and outbox semantics in that mode, including concurrent requests.
- Leave the normal profile and migrations unchanged.

**Non-Goals:**
- Make index-free persistence the default or a production deployment option.
- Change the HTTP contract, payload comparison rules, or order metrics.
- Guarantee uniqueness by adding any database index or unique constraint to the benchmark tables.

## Decisions

- **Use a separate Flyway location and runtime profile for the experiment.** The no-index profile uses its own initial schema scripts and is activated only by explicit benchmark configuration. Its order and outbox tables omit primary-key, unique, and foreign-key constraints that would create or require indexes; compatible non-indexing checks may remain. The normal migration location is unchanged.
- **Serialize writes by order identity inside the existing transaction.** Before looking up or inserting an order, the no-index path acquires a transaction-scoped PostgreSQL advisory lock derived from `orderId`. The lock covers the lookup, insert, and corresponding outbox operation. Requests for the same ID therefore observe the committed first result even when handled by different service instances; hash collisions only serialize unrelated orders.
- **Replace outbox conflict handling with an explicit locked lookup.** Under the same order lock and transaction, check for the deterministic outbox identity before inserting. Keep order and outbox writes atomic. The no-index path does not use `ON CONFLICT` or duplicate-key exceptions for correctness.
- **Keep the default path separate.** Profile-specific persistence behavior is selected only for the benchmark mode so the existing unique-index-based concurrency behavior remains intact for normal startup.

## Risks / Trade-offs

- [Advisory-lock key collisions can serialize unrelated orders] → Use a stable hash of the complete order identity; collisions affect throughput, not correctness.
- [A code path may bypass the order lock and duplicate an outbox row] → Centralize no-index order/outbox persistence and cover normal, replay, conflicting, and concurrent cases in database-backed integration tests.
- [Starting the profile against a database initialized with normal migrations could leave indexes in place] → Use a separate schema location and a fresh disposable database, and verify the index catalog before benchmarking.

## Migration Plan

1. Add no-index schema scripts outside the normal migration location and profile-specific selection.
2. Implement locked order lookup/insert and locked outbox lookup/insert in the no-index path.
3. Add database-backed tests for replay responses, concurrent equivalent and conflicting requests, and exactly-once outbox persistence; retain and run normal-profile tests.
4. Start the service only through the platform no-index overlay, verify that both application tables have zero indexes, and run the benchmark.
5. Roll back by omitting the no-index profile; no normal schema migration or rollback is required.
