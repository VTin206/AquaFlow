# Tra cứu đơn không cần tài khoản

Trang `/track` cho khách (kể cả khách vãng lai) xem đơn của mình. Số điện thoại dễ bị người khác biết, nên chỉ số điện thoại thì **không** mở được tên, địa chỉ hay sản phẩm.

| Cách tra | Thấy gì |
| --- | --- |
| Số điện thoại | Tối đa 10 đơn gần nhất: mã đơn đã che (`AF-••••QX`), ngày đặt, tổng tiền, còn phải trả, trạng thái. Không có liên kết riêng. |
| Mã đơn + số điện thoại | Đơn đầy đủ kèm liên kết riêng `trackingToken`. |
| Liên kết riêng `/track/{token}` | Đơn đầy đủ. Khách nhận liên kết này ngay sau khi đặt đơn. |

Mã đơn đầy đủ có trên trang xác nhận sau khi đặt (nút sao chép mã). Khách có tài khoản xem mọi đơn ở "Đơn hàng của tôi".

## API

| Method | Đường dẫn | Ghi chú |
| --- | --- | --- |
| POST | `/api/v1/order-tracking/phone-lookups` | Body `{ "phone" }`. Trả danh sách `TrackedOrderSummary`: `maskedOrderCode`, `status`, `fulfillmentType`, `paymentStatus`, `deliveryFailed`, `total`, `paid`, `due`, `createdAt`, `deliveredAt`, `cancelledAt`. Không có `orderCode`, `trackingToken`. 404 khi không có đơn. |
| POST | `/api/v1/order-tracking/lookups` | Body `{ "orderCode", "phone" }`. Trả `PublicOrderResponse` (số điện thoại đã che) kèm `trackingToken`; đơn cũ chưa có thì cấp mới. Mã sai và số sai cùng trả 404 với một thông báo. |
| GET | `/api/v1/order-tracking/{token}` | Đơn đầy đủ theo liên kết riêng. |

Hai API tra cứu dùng chung giới hạn **10 lần mỗi 15 phút** cho mỗi IP. Mã đơn có 6 ký tự ngẫu nhiên, danh sách chỉ lộ 2 ký tự cuối, nên người lạ phải đoán 4 ký tự (gần một triệu khả năng) với 10 lần thử. Liên kết riêng giới hạn 240 lần mỗi 15 phút (trang tự làm mới).

## Kiểm thử

- BE: `OrderTrackingServiceTest` (che mã, không cấp liên kết khi tra theo số), `OrderTrackingControllerTest` (JSON không có `orderCode`/`trackingToken`/tên/địa chỉ), `OrderTrackingPostgresIntegrationTest` (tra số trên DB thật, chi tiết chỉ mở bằng mã đơn).
- FE: `TrackPage.test.tsx` (danh sách không bấm được, kể cả khi chỉ có một đơn; nhập đúng mã mới mở; sai mã báo lỗi), `orderTrackingApi.test.ts`.
