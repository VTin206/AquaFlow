# Phí giao trước khi đặt hàng

Checkout thật gọi `POST /api/v1/delivery-quotes` (không cần đăng nhập):

```json
{"items":[{"productId":1,"quantity":2}],"stairFloor":2}
```

API trả `subtotal`, `baseFee`, `stairsFee`, `deliveryFee`, `total` và `fees` (mức phí đang áp dụng theo Cài đặt cửa hàng: `freeFromUnits`, `smallOrderFee`, `stairsPerJug`), để trang đặt hàng hiện đúng cách tính. Giá sản phẩm lấy từ DB; sản phẩm ngừng bán bị từ chối. Báo phí không giữ hàng.

Chính sách (mức mặc định, cửa hàng đổi được ở trang Cài đặt):

- Dưới 3 sản phẩm: phí cơ bản 15.000đ; từ 3 sản phẩm miễn phí cơ bản.
- Bình và thùng (đơn vị `Bình`/`Thùng`, không phân biệt hoa thường hay dấu) chịu phụ thu thang bộ theo từng cái: lầu 1 là 2.000đ, lầu 2 là 4.000đ, lầu 3 là 8.000đ, từ lầu 4 là 12.000đ mỗi bình/thùng. Chai, lon lẻ không tính.
- `stairFloor` từ 0 đến 30; 0 là tầng trệt hoặc có thang máy. Không tính khoảng cách/khu vực. Miễn phí cơ bản không miễn phụ thu thang bộ.
- Tổng này chưa gồm cọc vỏ; checkout giải thích tiền cọc riêng.

Tạo đơn khách vãng lai hoặc CUSTOMER gửi thêm `stairFloor` và `expectedTotal`. Backend tính lại bằng cùng công thức, lưu `delivery_fee`, ghi số tầng trong ghi chú đơn để nhân viên xem. Nếu tổng tiền khác báo giá, trả HTTP 409 trước khi lưu; checkout tải lại báo phí để khách kiểm tra và đặt lại. Client cũ không gửi `expectedTotal` vẫn dùng phí do BE tính, tầng mặc định 0.

Áp dụng cho mọi đơn DELIVERY mới, kể cả đơn nhân viên nhận qua điện thoại hoặc tại quầy (`POST /sales/orders` nhận `stairFloor`, mặc định 0). Không sửa phí của đơn cũ.

## Sửa đơn (V43)

- V43 thêm cột `orders.stair_floor` (0–30, NULL được) và điền cho đơn web cũ từ dòng ghi chú "Số tầng đi thang bộ: N". Đơn mới WEB/DELIVERY lưu số tầng vào cột này (vẫn ghi thêm vào ghi chú như trước).
- Nhân viên sửa đơn chờ xác nhận/đã xác nhận (`PUT /sales/orders/{id}`): đơn DELIVERY có số tầng thì phí giao được tính lại theo dòng hàng mới, số tầng đã lưu và mức phí hiện hành. Tổng mới nhỏ hơn số khách đã trả thì phần dư thành số phải hoàn (`refundDue`), nhân viên ghi nhận hoàn tiền ở mục Thanh toán của đơn. Đơn cũ không có số tầng (cột NULL) giữ nguyên phí giao cũ.
- Trang tra cứu đơn trả thêm `depositRequested`: khách báo chưa có vỏ khi đặt, để hiện tiền cọc thu riêng khi giao (không nằm trong `total`).
- Sửa ghi chú không làm mất số tầng, vì phí tính theo cột chứ không theo ghi chú.

## Đơn đặt qua chat (V44)

- Đơn MESSAGE giao tận nơi tính phí giao như đơn WEB (cùng công thức, mức phí trong cài đặt cửa hàng), lưu `orders.stair_floor` và ghi số tầng vào ghi chú. Sửa đơn chat sau đó cũng tính lại phí như đơn web. Đơn chat tạo trước bản này có `stair_floor` NULL nên giữ phí cũ (0).
- V44 thêm `order_drafts.stair_floor` (0–30, mặc định 0). `PUT /message-orders/drafts/{id}` nhận thêm `stairFloor` (không gửi thì giữ số đang lưu). Bản nháp trả thêm `stairFloor`, `deliveryFee`, `total`.
- `POST /message-orders/drafts/{id}/confirm` nhận thêm `total` (không bắt buộc); khác tổng hiện tại thì 409 để khách tải lại. Trang chat hiện phí giao và tổng, có ô số tầng.
- Zalo không có ô số tầng: phí tính cho tầng 0, tin tóm tắt ghi rõ phí giao, tổng tiền và nhắc nhà đi thang bộ báo cửa hàng.
- Xác nhận đơn chat dùng cùng quy tắc tự giữ hàng với đơn web: đủ hàng thì "Đã xác nhận", thiếu hàng thì đơn vẫn được tạo ở "Chờ xác nhận" để cửa hàng xử lý, thay vì từ chối khách.

Kiểm tra tại `/shop`: thêm 2 bình, mở checkout: phí 15.000đ; nhập 2 tầng: 23.000đ. Thêm bình thứ ba: phí cơ bản 0, phụ thu 12.000đ. Tắt API: hiển thị lỗi/thử lại, không cho đặt đến khi có báo phí hợp lệ.
