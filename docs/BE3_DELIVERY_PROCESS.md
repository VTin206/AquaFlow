# BE3 delivery process

## Public REST contract

All endpoints require a JWT. ADMIN/SALES_STAFF may dispatch and inspect returns. DELIVERY_STAFF may read history and record a result only for their own assigned trip; CUSTOMER cannot access these resources.

| Method | Resource | Result |
| --- | --- | --- |
| POST | `/api/v1/delivery/assignments/{id}/dispatch` | 201 dispatch receipt; Location points to the existing order receipt |
| POST | `/api/v1/delivery/assignments/{id}/attempts` | 201 attempt; Location points to its detail |
| GET | `/api/v1/delivery/assignments/{id}/attempts` | Attempt history, including inactive historical assignments |
| GET | `/api/v1/delivery/assignments/{id}/attempts/{attemptId}` | Scoped attempt detail |
| POST | `/api/v1/delivery/attempts/{id}/return-inspection` | 201 inspection; Location points to inventory return detail |

Adding a CONFIRMED order to a trip moves it to PREPARING; staff no longer press a separate "prepare" step. Removing the order from the trip or cancelling the trip before dispatch moves it back to CONFIRMED with its stock still reserved.

Dispatch has no required request body. It requires an active assignment on a CREATED trip and a DELIVERY order in PREPARING. It exports every order line in the target assignment transaction. Stock export must succeed before the status becomes OUT_FOR_DELIVERY; any failure rolls the assignment back. Duplicate assignment dispatch returns 409 without another stock movement. COUNTER keeps its legacy handover flow and is not eligible for a delivery assignment.

Attempt body: `{ "outcome": "FAILED", "failureReason": "Customer absent", "note": "..." }`, or `{ "outcome": "SUCCESS", "recipientName": "Actual recipient" }`. The trip must be IN_PROGRESS. The server records the timestamp. Each assignment accepts one outcome; a failed outcome cannot be overwritten by another attempt on the same assignment. Success sets DELIVERED, never COMPLETED. Failure only records the result and flag: no restock or reservation release.

Inspection supports actual received quantities and multiple receipts; see [Partial inventory returns](PARTIAL_INVENTORY_RETURNS.md). The order and assignment are derived from the attempt, not trusted from a client-supplied order id. Only the latest failed attempt on the assignment currently pending warehouse inspection is accepted, after the trip is settled. Damaged/expired goods are excluded from sellable stock. Unreceived quantities stay pending and block redelivery. Replaying the same requestId returns the saved receipt without restocking twice.

`GET /api/v1/inventory/returns/pending` now includes `attemptId`. The warehouse UI uses it to submit inspection. After inspection the order is CANCELLED; `POST /delivery/trips/{id}/orders` with `{ "orderId": 123, "redelivery": true }` checks completed returns, creates new reservations and a new assignment, and prepares the order. Dispatch again uses the new assignment. Prior receipts, assignments and attempts remain readable.

Cancelling an order through `PATCH /api/v1/orders/{id}/status` (`CANCELLED`) while it sits on a trip that has not left (`CREATED`, not yet dispatched) also removes its assignment, so the remaining orders can still be dispatched and the trip can start. The trip row is locked before the order, the same lock order as the trip endpoints. A prepared redelivery (PREPARING after a failed delivery) is cancelled the same way as removing it from the trip: only the new redelivery reservation is released, earlier dispatch history is kept, and the order returns to CANCELLED with `deliveryFailed` so it can be redelivered later.

The existing trip-wide dispatch and trip/order attempt URLs are retained for compatibility and use the same underlying rules. Trip-wide dispatch processes each active assignment independently, so a committed assignment is not rolled back when a later assignment fails; already dispatched orders are skipped without exporting them twice. FE uses assignment attempt APIs, adds a per-order Dispatch button, and submits inspection through the attempt resource.

## Verification

PostgreSQL integration tests cover the new URLs, permissions/ownership, validation, duplicate dispatch/inspection, blocked retry on failed assignment, failure without RETURN, redelivery with a new assignment and two immutable dispatch receipts, and final DELIVERED state. Existing suites cover concurrent dispatch, stock shortage/transaction rollback, damaged/expired returns and generic status-transition restrictions. Frontend adapter tests assert the new paths and request bodies.
