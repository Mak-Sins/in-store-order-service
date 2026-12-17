# Design

## Context

See `proposal.md` for motivation and `specs/in-store-order-processing/spec.md` for the summary contract. The recent-order query already projects selected values from PostgreSQL JSONB and the summary DTO omits null fields. Delivery orders may contain `deliveryAddress.city`; pickup and legacy orders may have no address.

## Goals / Non-Goals

**Goals:**
- Project only the city value needed by the dashboard.
- Preserve the current order limit, deterministic ordering, and read-only query.
- Keep pickup and legacy order summaries compatible.

**Non-Goals:**
- Change order validation, persistence, the submission API, or database schema.
- Return the full order payload or expose other address fields.

## Decisions

- Extend the recent-order projection to select `deliveryAddress.city` from the persisted JSONB payload and add the optional city value to the summary DTO. This reuses the saved order as the source of truth without duplicating city in a new column.
- Omit `city` from JSON when no non-empty value is available, consistent with the DTO's existing null-field serialization behavior. The dashboard will treat an absent city as unknown.
- Add query and controller coverage for an in-store delivery with city, a pickup or legacy order without city, and the continued absence of the full payload. Preserve the existing sorting and 30-order limit checks.
- This API change can be applied independently of the Delivery and Online Order API changes. Apply the dashboard UI change only after all three service APIs are deployed.

## Risks / Trade-offs

- **[Risk] Pickup and older orders have no city** → Keep the field optional and render an explicit unavailable value in the dashboard.
- **[Risk] JSONB rows may contain missing or empty address fields** → Project the city as nullable and avoid making the recent-order query fail for those rows.
- **[Risk] Exposing more order data than intended** → Add only the city projection and keep payload/hash excluded from the response.

## Migration Plan

No schema migration is required. Deploy this service change before the dashboard UI begins expecting `city`; rollback only removes the optional summary field and does not affect order persistence.
