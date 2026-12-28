# Staff accounts

Store owners (`ADMIN`) manage staff at **Quản lý → Nhân viên** (`/staff`). They can create sales accounts and manage existing staff. Local bootstrap seeds the owner and customer accounts.

Existing `SALES_STAFF` and `DELIVERY_STAFF` accounts retain their current sign-in and API permissions through `POST /api/v1/auth/login` and `GET /api/v1/auth/me`. Historical activity remains visible in the audit log. Administrators can still manage existing accounts through these API resources:

| Resource | Method | Access |
| --- | --- | --- |
| `/api/v1/admin/staff` | GET, POST | ADMIN |
| `/api/v1/admin/staff/{id}` | GET, PUT | ADMIN |
| `/api/v1/admin/staff/{id}/password` | PUT | ADMIN |

`POST /api/v1/admin/staff` accepts `fullName`, `email`, optional `phone`, `role` (only `SALES_STAFF`) and `password`. It returns 201 with the active account and a Location header. Email is trimmed and normalized to lowercase. An existing email returns 409. Other roles return 400.

The profile update changes `fullName`, phone and status (`ACTIVE`/`INACTIVE`). Email and role are fixed. The password subresource returns 204. Creation and password reset require 12–72 characters and at most 72 UTF-8 bytes. Passwords are BCrypt hashed and omitted from responses and audit payloads. Changing the password or status invalidates existing access tokens even if the account is later re-enabled.

Setting `INACTIVE` on a staff member who still runs an unsettled delivery trip (`CREATED` or `IN_PROGRESS`, as driver or, for old trips without a driver, as creator) returns HTTP 409 with the trip id. Settling a trip requires its operator to be active, so deactivating first would leave the trip unsettleable. Settle the trip, or reassign the driver while the trip is still `CREATED`, then deactivate. Editing name or phone without changing the status is not blocked.

The legacy resources return 400 for invalid input, 404 for a missing staff account or a non-staff ID, 401 for unauthenticated requests, and 403 for requests from other roles.

## Delivery collections

- `GET /api/v1/delivery/trips/{id}/collections`: receipts, current order balances, expected cash and bottles for handover.
- `POST /api/v1/delivery/trips/{id}/orders/{orderId}/collections`: `{requestId: UUID, amount, method: CASH|BANK_TRANSFER, bottlesReturned}`. ADMIN/SALES_STAFF or the assigned driver only.

Trip/order locks serialize collections. A request UUID is idempotent; reusing it with a different body returns 409. Overpayment is rejected, returned bottles cannot exceed the order's bottle-product quantity, and an empty collection is invalid. Positive amounts create a confirmed payment and SALE allocation, then update order payment status in the same transaction. A transfer should only be recorded after actual receipt. Bottle counts represent physical collection for trip handover; they do not create deposit refunds or modify the customer bottle ledger. Settlement validates collected cash/bottle totals when receipts exist; older trips without receipts retain manual settlement.

V15 added credential versions, case-insensitive email uniqueness and staff roles. V16 added delivery collection receipts.
