# Delivery REST API

Chủ cửa hàng (`ADMIN`) xử lý toàn bộ vòng đời chuyến trên `/delivery`. Tài khoản `SALES_STAFF` có quyền vận hành theo phân quyền hiện tại. Các trường `driver_id` và `driver_name` phục vụ dữ liệu và client cũ. Xem [API tài khoản nhân viên](STAFF_ACCOUNTS_API.md).

Migration V10 bổ sung chỉ mục và bảo vệ chi tiết hàng trên chuyến khỏi trùng lặp.
Phụ thuộc Dispatch V9; không xuất kho lần hai khi khởi hành.

## Phân quyền

- `ADMIN`, `SALES_STAFF`: tạo và cập nhật Trip, thêm/bỏ đơn, Dispatch, hủy chuyến chưa chạy và đối soát.
- `DELIVERY_STAFF`: role legacy chỉ giữ để đọc dữ liệu cũ; không còn workspace tài xế riêng.
- JWT bắt buộc; danh sách của tài xế được lọc bằng user ID phía server, không nhận tên/ID tài xế từ client để bỏ qua kiểm tra quyền.

## Tài nguyên

Base `/api/v1/delivery`.

| Method | Path | Kết quả |
| --- | --- | --- |
| GET | `/trips` | Danh sách chuyến theo quyền |
| POST | `/trips` | Tạo chuyến, `201` + `Location`; body `{driverId?, vehicleId?, vehicle?}`. `driverId` là nhân viên phụ trách (người đi giao); bỏ trống thì là người đang thao tác. 409 khi người hoặc xe đang ở chuyến khác. |
| GET | `/trips/{id}` | Chi tiết chuyến, đơn, hàng theo lô và biên bản đối soát |
| PATCH | `/trips/{id}` | `{status: "CANCELLED"}`; chỉ hủy chuyến `CREATED` |
| PUT | `/trips/{id}/driver` | `{driverId}`; đổi nhân viên phụ trách của chuyến `CREATED`. Người mới phải active và chưa ở chuyến khác (409) |
| POST | `/trips/{id}/orders` | `{orderId}`; gán đơn DELIVERY đã CONFIRMED (tự chuyển sang PREPARING), `201` + `Location` |
| POST | `/trips/{id}/dispatch` | Dispatch lần lượt từng Assignment active; mỗi Assignment có transaction riêng |
| POST | `/trips/{id}/orders/{orderId}/dispatch` | Dispatch đúng Assignment này, độc lập với các đơn khác trong Trip; `201` + `Location` |
| GET | `/trips/{id}/orders/{orderId}` | Chi tiết đơn trong chuyến |
| DELETE | `/trips/{id}/orders/{orderId}` | Bỏ đơn khi chuyến chưa chạy; trả chuyến sau cập nhật |
| PUT | `/trips/{id}/departure` | Xác nhận khởi hành, không cần body; gọi lại không tạo thêm hàng trên chuyến |
| POST | `/trips/{id}/orders/{orderId}/attempts` | Tạo lần giao, `201` + `Location` |
| GET | `/trips/{id}/orders/{orderId}/attempts` | Lịch sử giao của đơn trên chuyến |
| GET | `/trips/{id}/orders/{orderId}/attempts/{attemptId}` | Một lần giao |
| PUT | `/trips/{id}/settlement` | Ghi biên bản đối soát một lần, kết thúc chuyến |
| GET | `/trips/{id}/settlement` | Biên bản đối soát (`404` nếu chưa có) |
| GET | `/drivers` | Nhân viên phụ trách được chuyến (ADMIN, SALES_STAFF, DELIVERY_STAFF đang hoạt động), kèm `busyTripId` là chuyến đang giữ người đó; ADMIN/SALES_STAFF |
| GET | `/available-orders` | Đơn DELIVERY đã giữ hàng (CONFIRMED, PREPARING) chưa thuộc chuyến nào hoặc đủ điều kiện redelivery sau kiểm nhận; chỉ ADMIN/SALES_STAFF |
| DELETE | `/available-orders/{orderId}` | Khách không nhận lại đơn giao thất bại đã kiểm hàng hoàn: đơn hủy hẳn, rời danh sách chờ; `204`, `409` nếu đơn không chờ giao lại; ADMIN/SALES_STAFF |

Kết quả giao:

```json
{ "outcome": "SUCCESS", "recipientName": "Nguyễn An", "note": "Đã bàn giao" }
```

Hoặc `{ "outcome": "FAILED", "failureReason": "Khách vắng nhà" }`.
Thành công bắt buộc người nhận; thất bại bắt buộc lý do. Đơn thành công không ghi thêm lần giao.

Đối soát:

```json
{ "cashReported": 100000, "cashConfirmed": 100000,
  "bottlesExpected": 3, "bottlesConfirmed": 3, "note": "Đã bàn giao" }
```

Tiền và vỏ không âm; tiền tối đa 12 chữ số nguyên, 2 chữ số thập phân.
Có chênh lệch phải ghi chú. Phải có kết quả cho mọi đơn trước khi đối soát.
Khách trả vỏ: `GET /assignments/{id}/bottles` có `lines[].returnable` là số vỏ loại đó khách đang giữ, gồm vỏ nợ từ đơn trước. `POST /assignments/{id}/bottle-returns` nhận tối đa số này (409 nếu hơn); vỏ nhận thêm được trừ vào sổ vỏ của khách và cộng vào số vỏ chuyến phải nộp.

Biên bản ghi số liệu bàn giao thực tế, chưa thay thế module thanh toán/công nợ/sổ vỏ.

## Trạng thái và tồn kho

- Chuyến: `CREATED → IN_PROGRESS → COMPLETED`; `CREATED → CANCELLED`.
- Chỉ xếp đơn `DELIVERY` đã `CONFIRMED` vào Trip `CREATED`; đơn tự chuyển sang `PREPARING` khi lên chuyến (đơn cũ đang `PREPARING` vẫn xếp được); một đơn không được có Assignment hoạt động thứ hai.
- Mỗi nhân viên chỉ phụ trách một chuyến chưa giao xong (`CREATED`, hoặc `IN_PROGRESS` còn đơn chưa có kết quả); chuyến chỉ chờ đối soát không tính. FE khóa sẵn người đang bận, máy chủ vẫn kiểm tra lại.
- Chỉ Dispatch khi Trip có nhân viên phụ trách đang hoạt động. Endpoint Trip-wide gọi từng Assignment bằng transaction riêng.
- Dispatch riêng Assignment yêu cầu chính đơn đó đang `PREPARING` và Assignment thuộc Trip mục tiêu, active; thất bại ở Assignment khác không rollback đơn đã Dispatch trước đó.
- API Dispatch theo đơn cũng kiểm tra Assignment hoạt động, Trip `CREATED` và tài xế hợp lệ; không thể xuất DELIVERY trước khi gán Trip.
- Khởi hành yêu cầu nhân viên phụ trách active, có đơn và mọi đơn đã Dispatch. Chi tiết hàng lấy từ phiếu xuất gốc; không trừ tồn lần nữa.
- Giao thành công: đơn `DELIVERED`, ghi thời gian nhận và số hàng đã giao; thanh toán giữ nguyên.
- Giao thất bại: giữ `OUT_FOR_DELIVERY`, bật `delivery_failed`, lưu lý do. Có thể ghi lần giao tiếp trên cùng chuyến.
- Hủy Trip hoặc bỏ đơn khỏi Trip khi chuyến còn `CREATED` giải phóng Assignment và đưa đơn về `CONFIRMED`, vẫn giữ hàng, để sửa, hủy hoặc điều phối lại. Đơn đã Dispatch thì hàng về lại đúng lô (thêm dòng `RETURN` trong sổ kho) và phiếu xuất của lần đó bị bỏ. Chuyến đã khởi hành thì không bỏ hay hủy được (`409`).
- Đơn giao thất bại chỉ được xếp giao lại sau khi kho nhận và kiểm tra hàng hoàn; hàng bán được cần reservation mới, lịch sử Dispatch cũ được giữ nguyên.
- Các thao tác ghi khóa chuyến; thêm đơn còn khóa đơn. Unique index ngăn một đơn xuất hiện ở hai chuyến hoạt động.

## Lỗi và FE

`400`: dữ liệu thiếu/sai; `401`: chưa đăng nhập; `403`: sai quyền hoặc truy cập chuyến của tài xế khác;
`404`: không có tài nguyên; `409`: trạng thái xung đột, đơn đã được xếp, lặp kết quả thành công hoặc đối soát.

 FE `/delivery` gọi API thật cho tài khoản thật; demo vẫn dùng dữ liệu mẫu.
Giao diện có trạng thái tải, lỗi/thử lại, danh sách rỗng và làm mới sau thao tác; tự tải lại chuyến mỗi 15 giây.
Người vận hành xem sản phẩm, lô, số lượng, gọi khách, mở chỉ đường và ghi kết quả ngay trên trang Giao hàng. Lịch sử giao đọc từ API.

## Kiểm thử

`DeliveryPostgresIntegrationTest` chạy khi có `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` trỏ tới PostgreSQL test riêng.
Bao phủ luồng thành công/thất bại/giao lại/đối soát, hủy chuyến, trạng thái không hợp lệ,
quyền theo tài xế và role, HTTP 201/Location, validation, chống nhân đôi hàng lúc khởi hành,
và hai chuyến đồng thời tranh một đơn. Các test giao hàng không tạo payment hoặc nhập lại tồn.

FE: `npm test` kiểm tra adapter gửi đúng method/path/body và giữ nguyên lỗi 403.
Để kiểm tra thủ công, đăng nhập ADMIN, tạo chuyến trên trang Giao hàng, thêm đơn DELIVERY đang chuẩn bị, xuất kho, khởi hành, ghi kết quả và đối soát.
