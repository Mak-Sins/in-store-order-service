# Tasks

## 1. Recent-Order Endpoint

- [x] 1.1 Implement the complete `GET /api/v1/orders/recent` route with its response record and query service, including SQL projection of product IDs and optional fulfillment type from JSONB; extend `OrderControllerTests` to verify the response shape and read-only routing, then run `mvnw.cmd -Dtest=OrderControllerTests test`.
- [ ] 1.2 Add the `(submitted_at DESC, order_id ASC)` Flyway index and extend `OrderPersistenceIntegrationTests` and `OrderSchemaMigrationTests` to verify projection, ordering, the 30-row limit, version 1/2 fulfillment behavior, unchanged order and delivery-outbox state, and index creation; run both test classes with the Maven wrapper.
- [ ] 1.3 Update the service README to identify the endpoint as temporary and local-development-only, document its response fields and loopback exposure, and correct the existing order-version description to reflect version 1 and 2 support; verify the documentation matches the implemented API and platform Compose binding `127.0.0.1:8082:8080`.
