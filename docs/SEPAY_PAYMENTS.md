# Thanh toán chuyển khoản qua SePay

## Quy tắc

- Mỗi đơn có một mã thanh toán dạng `DH` + 8 ký tự (bỏ 0/O/1/I/L), ví dụ `DH7K2M9QXP`. Khách ghi mã vào nội dung chuyển khoản.
- Mã được tạo khi khách mở thông tin thanh toán lần đầu. Số tiền luôn bằng số còn phải thu hiện tại; nếu nhân viên đã thu một phần thì mã giữ nguyên, số tiền giảm theo.
- Webhook chỉ tự ghi phiếu thu khi **đủ cả** các điều kiện: tiền vào, đúng số tài khoản trong Cài đặt cửa hàng, có mã thanh toán hợp lệ, đơn đã xác nhận và chưa hủy, số tiền **bằng đúng** số còn phải thu.
- Phiếu thu tự động là `BANK_TRANSFER`, mã giao dịch `SEPAY-<id SePay>`, người ghi hiển thị "SePay (tự động)". Phiếu đi qua cùng sổ `payments`/`payment_allocations` nên công nợ, báo cáo và trạng thái thanh toán cập nhật như phiếu nhân viên ghi ([thanh toán và công nợ](PAYMENTS_RECEIVABLES.md)).
- Mỗi giao dịch SePay chỉ được ghi một lần (khóa duy nhất theo `id` SePay). SePay gửi lại webhook thì trả `DUPLICATE` và không ghi thêm.
- Các trường hợp còn lại được lưu để đối soát thủ công, không tự ghi tiền:

| result | Nghĩa |
| --- | --- |
| `UNMATCHED` | Không tìm thấy mã thanh toán trong nội dung |
| `UNDERPAID` / `OVERPAID` | Chuyển thiếu / thừa so với số còn phải thu |
| `WRONG_ACCOUNT` | Không phải tài khoản nhận tiền của cửa hàng |
| `OUTGOING` | Giao dịch tiền ra |
| `ORDER_CLOSED` | Đơn chưa xác nhận hoặc đã hủy |

Nhân viên xử lý các giao dịch này bằng màn ghi phiếu thu/hoàn hiện có.

## API

| Method | Đường dẫn | Quyền | Mục đích |
| --- | --- | --- | --- |
| GET | `/api/v1/customer/orders/{id}/payment-request` | CUSTOMER (đơn của mình) | Lấy hoặc tạo mã thanh toán |
| POST | `/api/v1/payments/sepay/webhook` | SePay, header `Authorization: Apikey <key>` | Nhận giao dịch |
| GET | `/api/v1/sales/sepay-transactions?result=UNMATCHED` | ADMIN, SALES_STAFF | Giao dịch đã nhận (200 dòng mới nhất), lọc theo result |

`payment-request` trả:

```json
{ "orderId": 12, "status": "PENDING", "paymentCode": "DH7K2M9QXP", "amount": 100000,
  "bankName": "MB Bank", "bankAccount": "0123456789", "bankHolder": "AQUAFLOW" }
```

- `status`: `PENDING` (đang chờ tiền), `PAID` (đã thu đủ), `UNAVAILABLE` (đơn chưa xác nhận/đã hủy hoặc cửa hàng chưa nhập tài khoản ngân hàng). Khác `PENDING` thì `paymentCode` và `amount` là `null`.
- FE dựng QR bằng `TransferQr` hiện có với nội dung chuyển khoản là `paymentCode`, rồi gọi lại API này vài giây một lần để thấy `PAID`.

Webhook trả `200 {"success": true, "result": "..."}`; sai hoặc thiếu key trả 401; chưa cấu hình key trả 503.

## Cấu hình

| Biến | Lưu ý |
| --- | --- |
| `SEPAY_WEBHOOK_API_KEY` | Chuỗi ngẫu nhiên tự đặt, nhập giống hệt ở SePay. Để trống thì webhook tắt (503). |

Số tài khoản nhận tiền lấy từ **Cài đặt cửa hàng → Ngân hàng**, không cấu hình riêng.

Trên SePay (my.sepay.vn):

1. **Cấu hình công ty → Cấu trúc mã thanh toán**: tiền tố `DH` (mặc định của SePay), hậu tố 8 ký tự chữ và số.
2. **Tích hợp WebHooks → Thêm**: sự kiện *Có tiền vào*, URL `https://<tên miền>/api/v1/payments/sepay/webhook`, chứng thực *API Key* bằng `SEPAY_WEBHOOK_API_KEY`, **không** bỏ qua giao dịch thiếu mã (để chúng vào danh sách đối soát).
3. Chạy máy cá nhân thì mở đường hầm HTTPS (`cloudflared tunnel --url http://localhost:8080` hoặc ngrok) và dùng URL đó.

## Kiểm thử

`SepayPostgresIntegrationTest` chạy trên database riêng: khớp đúng một lần và webhook gửi lại, sai mã, thiếu tiền, thừa tiền, sai tài khoản, tiền ra, đơn đã hủy, số tiền theo phần còn lại sau khi thu tiền mặt, hai webhook trùng đến cùng lúc, và chứng thực API key. `SepayServiceTest` kiểm tra cách tìm mã trong nội dung chuyển khoản.

### Kết quả SePay Test Mode (2026-12-05)

Backend chạy trên database test riêng, SePay gọi qua cloudflared quick tunnel, tài khoản MB sao chép từ LIVE, cấu trúc mã `DH[A-Za-z0-9]{8}`. Đơn thử 10.000 ₫ có mã `DHTEST2345`.

| Giao dịch SePay | Nội dung | Số tiền | Kết quả | Đơn sau giao dịch |
| --- | --- | --- | --- | --- |
| 57939 | `DHTEST2345` | 10.000 | `MATCHED`, phiếu thu `SEPAY-57939` | `PAID` |
| 57941 | `chuyen tien` | 10.000 | `UNMATCHED` | không đổi |
| 57942 | `DHTEST2345` (đơn đã trả đủ) | 5.000 | `OVERPAID` | vẫn `PAID`, chỉ 1 phiếu thu 10.000 |
| 105005043 (LIVE, MoMo → MB) | `160286539304-DHJV94NFX2-CHUYEN TIEN-…MOMO` | 17.000 | `MATCHED` | `PAID`, đơn đặt trên web |

SePay ghi nhận cả bốn webhook thành công (HTTP 200). Dòng cuối là tiền thật: khách quét QR trên trang đơn bằng MoMo; MoMo tự thêm chữ trước và sau nội dung nhưng backend vẫn nhận đúng mã `DH…`.

Trang đơn của khách (`CustomerOrdersPage`) đã dùng `payment-request`: QR ghi mã `DH…`, hỏi lại 5 giây một lần và ẩn khung chuyển khoản khi đơn đã trả đủ.

Chưa làm: trang tra đơn cho khách vãng lai, màn đối soát giao dịch cho nhân viên, webhook ở chế độ LIVE của SePay.
