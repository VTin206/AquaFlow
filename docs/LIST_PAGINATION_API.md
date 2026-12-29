# Danh sách đơn hàng và khách hàng có phân trang

Trước đây `GET /api/v1/sales/orders` và `GET /api/v1/sales/customers` trả toàn bộ bảng; frontend tự lọc và đếm.
Dữ liệu càng nhiều thì càng chậm, và mỗi đơn còn tốn thêm một truy vấn lấy dòng hàng (N+1).
Hai API này nay lọc, tìm và phân trang ở PostgreSQL. Quyền giữ nguyên: ADMIN hoặc SALES_STAFF.

## Quy ước chung

- `page` bắt đầu từ 0 (mặc định 0); `size` từ 1 đến 100 (mặc định 20). Ngoài khoảng: 400.
- Trang vượt quá số trang: `items` rỗng, `total` vẫn đúng.
- Tìm kiếm `q` không phân biệt dấu tiếng Việt (kể cả đ/Đ), chữ hoa/thường và khoảng trắng thừa, giống `matchesSearch` ở frontend.
  Từ khóa trông như số điện thoại (`+84 901 234 567`, `0901-234-567`) còn được so theo chữ số, `+84`/`84` đổi về `0`.
  Ký tự `%` và `_` được tìm đúng nghĩa đen.
- Hàm SQL dùng chung: `af_search_text`, `af_phone_digits` (migration V26, cần extension `unaccent` có sẵn trong ảnh `postgres:16`).
  V26 gọi `unaccent` theo schema nơi extension được cài (Supabase cài trong schema `extensions`), không viết cứng `public`.
  DB đã chạy bản V26 cũ (trước bản sửa này) báo sai checksum khi khởi động: chạy `flyway repair` hoặc tạo lại DB local.

## Đơn hàng

### `GET /api/v1/sales/orders`

| Tham số | Ý nghĩa |
|---|---|
| `status` | Lặp lại được: `?status=PENDING&status=CONFIRMED`. Bỏ trống: mọi trạng thái, kể cả đơn hủy. |
| `fulfillment` | `COUNTER` hoặc `DELIVERY` |
| `payment` | `DUE`: còn phải thu; `SETTLED`: đã thu đủ. Đơn hủy không thuộc cả hai. |
| `q` | Mã đơn, tên/số điện thoại người nhận, tên sản phẩm trong đơn |

Sắp xếp theo mức ưu tiên xử lý, giống bảng Đơn hàng ở frontend (`compareOrderPriority`):

1. Giao thất bại: đơn chưa xong, lần giao gần nhất của phân công đang hiệu lực có `outcome = FAILED`.
2. Quá giờ hẹn: đơn giao chưa xong, `requested_delivery_at` đã qua.
3. Chờ xác nhận (`PENDING`).
4. Đang xử lý (`CONFIRMED`, `PREPARING`, `OUT_FOR_DELIVERY`).
5. Đã giao còn nợ (`DELIVERED`, `due > 0`).
6. Còn lại (đã xong, đã hủy).

Trong mức 1–5: việc cần làm sớm nhất trước, theo `requested_delivery_at`, không hẹn giờ thì theo `created_at`
(đơn "giao sớm nhất" cần làm ngay từ lúc đặt). Mức 6: mới tạo trước.

```json
{
  "items": [{ "id": 8, "orderCode": "AF-7KQ2MX", "status": "DELIVERED", "...": "các trường OrderResponse",
              "paid": 10000, "due": 60000, "refundDue": 0 }],
  "page": 0, "size": 20, "total": 21, "totalPages": 2,
  "statusCounts": { "PENDING": 3, "CONFIRMED": 1, "PREPARING": 0, "OUT_FOR_DELIVERY": 0, "DELIVERED": 5, "COMPLETED": 12, "CANCELLED": 0 }
}
```

Mỗi dòng có đủ trường `OrderResponse` (trải phẳng) cộng `paid`, `due`, `refundDue` từ view `order_payment_balances`,
nên không cần gọi `/sales/order-balances` để ghép công nợ. `lastAttemptFailed`: `true` khi đơn thuộc mức "Giao thất bại"
ở trên (trạng thái đơn vẫn là trạng thái cũ, thường là `OUT_FOR_DELIVERY`). `statusCounts` đếm trên **toàn bộ** đơn, không theo bộ lọc.

### `GET /api/v1/sales/orders/working-set?days=30`

Không phân trang: đơn còn việc phải làm (chưa giao xong và chưa hủy, hoặc `DELIVERED`/`COMPLETED` nhưng còn tiền phải thu
hoặc phải hoàn) cộng đơn tạo trong `days` ngày gần nhất (1–90, mặc định 30). Đơn đã giao và đã thu đủ, tạo trước `days`
ngày, không còn trong danh sách; chúng vẫn có ở trang Đơn hàng nhóm "Đã xong" (phân trang ở BE). Dùng cho các màn hình vận hành: đếm đơn chờ xác nhận, Tổng quan, giao hàng, gợi ý khi nhận đơn.
Kích thước không tăng theo số đơn lịch sử. Mỗi dòng có dạng như `items` ở trên.

### `GET /api/v1/sales/customers/{id}/orders`

Toàn bộ lịch sử đơn của một khách, mới nhất trước, dạng như `items` ở trên. 404 khi khách không tồn tại hoặc đã lưu trữ.

## Khách hàng

### `GET /api/v1/sales/customers`

| Tham số | Ý nghĩa |
|---|---|
| `q` | Mã `KH-xxx`, tên, số điện thoại, khu vực, địa chỉ giao của đơn gần nhất, email tài khoản web |
| `idle` | `all` (mặc định), `7`, `14`, `30`: chưa mua quá N ngày (ngày lịch giờ Việt Nam); `never`: chưa mua lần nào |
| `account` | Bỏ trống: mọi khách; `WEB`: có tài khoản web; `LOCKED`: tài khoản đang bị khóa; `NONE`: chưa có tài khoản |
| `sort` | `NAME` (mặc định), `ORDERS`, `LAST_ORDER`, `DEBT`, `BOTTLES`, `CREATED` |
| `direction` | `ASC` (mặc định) hoặc `DESC`. Khách chưa mua lần nào coi là nhỏ nhất. Trùng giá trị thì theo tên. |

```json
{
  "items": [{ "id": 3, "fullName": "Nguyễn Văn Đức", "phone": "0901234567", "...": "các trường CustomerResponse",
              "orderCount": 3, "lastOrderAt": "2026-11-10T08:00:00+07:00", "lastDeliveryAddress": "99 Lê Lợi",
              "due": 50000, "bottlesHeld": 2, "depositHeld": 100000,
              "accountEmail": "duc@example.com", "accountStatus": "ACTIVE" }],
  "page": 0, "size": 20, "total": 1, "totalPages": 1,
  "totals": { "customers": 120, "due": 1500000, "bottlesHeld": 85, "depositHeld": 4250000 }
}
```

Số liệu tính cùng quy tắc với các API cũ: `orderCount`/`lastOrderAt`/`lastDeliveryAddress` bỏ đơn hủy;
`due` bỏ đơn chờ xác nhận (như `/sales/customer-balances`); `bottlesHeld`/`depositHeld` như `/sales/bottle-balances`.
`totals` cộng trên **mọi** khách đang hoạt động, không theo bộ lọc.

### `GET /api/v1/sales/customers/{id}`

Trả một khách cùng dạng `items` ở trên (thêm trường so với `CustomerResponse` cũ, không bỏ trường nào).

`accountEmail`/`accountStatus` (`ACTIVE`, `INACTIVE`) là tài khoản khách tự đăng ký trên web, cả hai `null` khi chưa có.
Hồ sơ gắn với tài khoản quản trị (quản trị viên từng đặt hàng) coi như chưa có tài khoản khách.

### `POST /api/v1/admin/customers/{id}/account/lock` và `/unlock`

Khóa hoặc mở khóa tài khoản web của khách, chỉ `ADMIN`. Trả 204; gọi lại khi trạng thái không đổi thì không làm gì.
Khóa làm mọi phiên đăng nhập hết hiệu lực ngay, mở khóa không khôi phục phiên cũ. Hồ sơ, đơn, công nợ và sổ vỏ không đổi;
dùng được cả với hồ sơ đã lưu trữ. 404 khi không có khách, 409 khi khách chưa có tài khoản web. Có ghi nhật ký hoạt động.

### `DELETE /api/v1/admin/customers/{id}/account`

Xóa vĩnh viễn tài khoản web cùng hồ sơ và địa chỉ của khách **chưa phát sinh gì**, chỉ `ADMIN`. Trả 204, không khôi phục được;
email và số điện thoại đăng ký lại được. 404 khi không có khách; 409 khi khách chưa có tài khoản web, hoặc đã có đơn (kể cả đơn hủy),
sổ vỏ, tiền cọc, tin nhắn hay đơn nháp đặt qua tin nhắn. Nhật ký vẫn giữ, các dòng do chính khách tạo không còn tên người làm.

## Công nợ, sổ vỏ và phiếu nhập

Cùng dạng trang `{ items, page, size, total, totalPages }` (`page` từ 0, `size` 1–100, mặc định 20; sai thì 400).
`q` tìm không dấu theo tên hoặc số điện thoại, như danh sách khách.

| API | Gồm | Thứ tự |
|---|---|---|
| `GET /api/v1/sales/customer-balances?page&size&q` | Khách còn phải thu hoặc cần hoàn tiền (kể cả hồ sơ đã lưu trữ); không tính đơn chờ xác nhận | Còn phải thu nhiều trước, rồi cần hoàn |
| `GET /api/v1/sales/bottle-balances?page&size&q` | Sổ vỏ và cọc của mọi khách (kể cả hồ sơ đã lưu trữ) | Khách mới nhất trước |
| `GET /api/v1/purchase-receipts?status&page&size` | Phiếu nhập, lọc theo `DRAFT`/`CONFIRMED`/`CANCELLED`; thêm `statusCounts` đếm trên **mọi** phiếu | Ngày nhận mới nhất trước |

Trước đây ba API này trả mảng đầy đủ. `customer-balances` trước trả cả khách không còn nợ; nay chỉ trả khách còn khoản
phải xử lý (frontend vốn đã lọc như vậy).

`GET /api/v1/purchase-receipts/lot-sources`: nguồn nhập của từng lô (phiếu đầu tiên, ngày sản xuất, tổng số đạt đã nhập,
giá vốn ở phiếu đầu tiên), gộp từ phiếu đã nhập kho. Danh sách lô ở trang Kho dùng API này thay vì tải toàn bộ phiếu nhập.

## Frontend

- Trang Đơn hàng: nhóm "Cần xử lý" và "Đang thực hiện" chỉ gồm đơn chưa xong nên lọc và sắp xếp (giao sớm nhất trước)
  trên tập đơn đang xử lý như trước. Nhóm "Đã xong" và "Tất cả" phân trang ở BE, mới nhất trước, tắt sắp xếp theo cột.
- Trang Khách hàng: tìm, lọc, sắp xếp và phân trang ở BE; khách đã tích để xuất Excel được giữ khi lật trang.
- Tìm nhanh (Ctrl+K) tìm đơn và khách trên toàn bộ dữ liệu ở BE.
- Ô tìm kiếm gọi BE chờ ngừng gõ 300 ms (`useDebouncedValue`).
- Bản dùng thử vẫn lọc dữ liệu mẫu trong trình duyệt, cùng hình dạng dữ liệu với bản thật.
