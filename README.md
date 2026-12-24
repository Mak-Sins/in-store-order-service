# In-Store Order Service

The In-Store Order Service accepts version 1 and version 2 in-store orders over HTTP. The canonical contracts and fixtures are maintained by the sibling `food-ordering-platform` repository in `contracts/`.

## Submit an order

```http
POST /api/v1/orders
Content-Type: application/json
```

Example request (matching the platform's valid in-store fixture):

```json
{
  "schemaVersion": 1,
  "orderId": "22222222-2222-4222-8222-222222222222",
  "orderType": "IN_STORE",
  "submittedAt": "2026-12-02T10:05:00Z",
  "items": [
    {
      "productId": "coffee",
      "quantity": 1
    }
  ]
}
```

Requests must conform to the platform's version 1 or version 2 order schema at `../food-ordering-platform/contracts/order-v1.schema.json` or `../food-ordering-platform/contracts/order-v2.schema.json`. `orderType` must be `IN_STORE`; online orders belong to the Online Order Service. The schemas allow additional properties.

The service validates that `schemaVersion` is `1` or `2`, `orderId` is a UUID, `submittedAt` is an RFC 3339 date-time, and `items` is a non-empty array of objects with non-empty `productId` values and positive integer `quantity` values. Version 2 orders also require a `fulfillmentType` of `DELIVERY` or `PICKUP`; `DELIVERY` orders require a valid delivery address. Malformed JSON, unsupported versions, missing or invalid contract fields, and online orders are rejected before submission.

## Responses

| Status | Meaning |
| --- | --- |
| `201 Created` | A new valid order was persisted. Returned only after its transaction commits. |
| `200 OK` | An order with the same `orderId` and equivalent JSON content was already stored. Object key order and insignificant whitespace do not affect equivalence. |
| `400 Bad Request` | The request is malformed or invalid, uses an unsupported schema version, or is not an `IN_STORE` order. |
| `409 Conflict` | The `orderId` is already stored with different order content. |
| `5xx Server Error` | An unexpected persistence failure prevented the service from successfully processing the request. |

### Current implementation status

New orders are persisted transactionally and return `201` only after commit. Replays with equivalent canonical JSON return `200`; reusing an `orderId` with different content returns `409`. Concurrent duplicate submissions are resolved after the failed insert transaction rolls back: equivalent requests return `200`, while different content returns `409`.

## Recent orders (temporary local-development endpoint)

`GET /api/v1/orders/recent` is a temporary, read-only endpoint for the local operations dashboard. It is not a supported public API and must not be exposed on a publicly reachable host interface.

The endpoint returns a JSON array containing up to 30 orders, ordered by `submittedAt` descending and `orderId` ascending for ties. Each summary contains:

- `orderId`: order UUID
- `orderType`: order type (`IN_STORE`)
- `submittedAt`: submission timestamp
- `productIds`: product IDs in the order's item order
- `fulfillmentType`: present when the stored order includes it; omitted otherwise

Example response:

```json
[
  {
    "orderId": "22222222-2222-4222-8222-222222222222",
    "orderType": "IN_STORE",
    "submittedAt": "2026-12-02T10:05:00Z",
    "productIds": ["coffee", "tea"],
    "fulfillmentType": "PICKUP"
  }
]
```

In the platform's `compose.yaml`, the service is published as `127.0.0.1:8082:8080`, restricting host access to loopback. Keep that host binding loopback-only when running locally; do not change it to a public interface.

## Run with Docker

Build the image from this repository:

```text
docker build -t in-store-order-service:local .
```

The multi-stage image uses Java 21 and runs as UID/GID `10001`, not as root. Set the database connection variables in the environment where Docker runs the container:

```text
SPRING_DATASOURCE_URL=jdbc:postgresql://host.docker.internal:5432/in_store_orders
SPRING_DATASOURCE_USERNAME=in_store_service
SPRING_DATASOURCE_PASSWORD=<database-password>
```

Use a JDBC hostname and port reachable from inside the container. For a database container on a Docker network, use its network name and port instead of `host.docker.internal`.

```text
docker run --rm -p 127.0.0.1:8080:8080 --env SPRING_DATASOURCE_URL --env SPRING_DATASOURCE_USERNAME --env SPRING_DATASOURCE_PASSWORD in-store-order-service:local
```

Check readiness after PostgreSQL is available and the service has started:

```text
curl http://localhost:8080/actuator/health/readiness
```

### No-index experiment profile

The experimental `no-index` Spring profile selects the alternate Flyway migrations under `db/no-index-migration`. It is opt-in: without `SPRING_PROFILES_ACTIVE=no-index`, the service uses its normal indexed migrations. This profile does not create or isolate a database; point `SPRING_DATASOURCE_URL` to a dedicated disposable PostgreSQL database, never the normal `in_store_orders` database.

For a manually started container, set `SPRING_PROFILES_ACTIVE=no-index` alongside the usual datasource variables, for example:

```text
SPRING_PROFILES_ACTIVE=no-index
SPRING_DATASOURCE_URL=jdbc:postgresql://<disposable-db-host>:5432/in_store_orders_no_index
```

The profile currently changes only the schema. Do not submit benchmark orders with it until the remaining index-independent persistence changes are implemented.

## Metrics

The service exposes Prometheus-format metrics through Actuator:

```text
curl http://localhost:8080/actuator/prometheus
```

In addition to Spring runtime, HTTP, and HikariCP connection-pool metrics, the service exports:

- `food_order_persistence_total` with bounded `order_type`, `outcome`, and `failure_category` labels. Outcomes include `created`, `equivalent_replay`, `conflict`, and `error`.
- `food_order_persistence_duration_seconds`, a histogram of persistence attempts by `order_type`.

Metric labels never include order IDs, product IDs, payload values, or raw exception messages. Only the `health` and `prometheus` Actuator endpoints are exposed.

## Contract tests

Controller tests use the shared platform fixtures: the valid in-store fixture is accepted, the valid online fixture is rejected, and every invalid fixture is rejected. They also check that the canonical schema and fixture directories are present.

By default, tests expect the platform checkout at `../food-ordering-platform` relative to the service working directory. To use another location, set `FOOD_ORDERING_PLATFORM_DIR` to the platform repository directory before running the Maven tests:

```powershell
$env:FOOD_ORDERING_PLATFORM_DIR = 'X:\PRAKSA\food-ordering-platform'
.\mvnw.cmd test
```
