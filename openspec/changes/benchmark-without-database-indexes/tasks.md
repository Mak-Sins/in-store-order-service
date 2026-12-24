# Tasks

## 1. Opt-in zero-index schema

- [x] 1.1 Add a separate no-index Flyway location and explicit benchmark profile for the orders and delivery-outbox tables without primary-key, unique, or index-requiring foreign-key constraints; add a database-backed schema check and verify the benchmark tables have zero indexes while the normal migrations remain unchanged.
- [x] 1.2 Document how the service is selected for the disposable benchmark database and confirm the no-index profile is opt-in by testing normal startup with the existing indexed migrations.

## 2. Preserve order and outbox behavior

- [x] 2.1 Serialize no-index order submissions by order identity within the transaction and implement locked lookup/insert behavior for orders and delivery-outbox entries; verify new orders, equivalent replays, conflicting IDs, and outbox atomicity in integration tests.
- [x] 2.2 Add concurrent equivalent and conflicting duplicate-submission tests against the no-index profile; verify one order is persisted, replay/conflict responses remain correct, and no duplicate outbox event or server error occurs.
- [x] 2.3 Run the full service test suite in both normal and no-index profiles; verify existing normal-profile behavior and metrics remain unchanged.
