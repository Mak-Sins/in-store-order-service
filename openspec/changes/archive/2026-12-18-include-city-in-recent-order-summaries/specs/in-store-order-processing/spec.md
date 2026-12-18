# Spec Delta

## Purpose

Exposes concise recent in-store order summaries, including delivery city when persisted order data provides one, for local operational views.

## ADDED Requirements

### Requirement: Recent in-store order summaries expose the delivery city when available
The recent-order endpoint MUST expose the non-empty delivery city from a persisted order's delivery address without returning the full order payload.

#### Scenario: Delivery order has a city
- **WHEN** a recent in-store delivery order contains a non-empty `deliveryAddress.city`
- **THEN** its summary includes that value as `city`

#### Scenario: Pickup or address-less order has no city
- **WHEN** a recent in-store order has no usable delivery address city
- **THEN** its summary omits `city` and continues to include the existing summary fields

#### Scenario: City is returned without exposing the payload
- **WHEN** a recent in-store order summary includes a city
- **THEN** the response does not include the full persisted payload or its hash
