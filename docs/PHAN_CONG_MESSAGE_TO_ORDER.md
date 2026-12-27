# Giao việc AI Message-to-Order

## Mục đích

Giúp khách đặt nước bằng tin nhắn trên Website Chat và Zalo OA, giảm việc nhập lại thông tin đơn. AquaFlow lập bản nháp để khách kiểm tra và chỉnh sửa. Đơn chính thức và giữ kho chỉ phát sinh khi khách xác nhận. Với khách chọn chuyển khoản, SePay giúp đối soát giao dịch và cập nhật trạng thái thanh toán của đơn.

Website Chat và Zalo OA dùng Gemini để phân tích tin nhắn tiếng Việt, trích xuất sản phẩm, số lượng và thông tin giao hàng. Backend đối chiếu kết quả với danh mục thực tế và hỏi lại khách khi thông tin thiếu hoặc chưa rõ.

## Hiện trạng

Nhánh làm việc là `feat/be-message-to-order`. Website Chat, đơn nháp, parser mock và adapter Zalo/SMS đã có. Lượt hồi quy ghi nhận 562 ca backend và 381 ca frontend đạt. Flyway đã áp dụng V40 trên PostgreSQL test. Các phần còn lại là tích hợp Gemini và SePay, hoàn thiện giao diện thanh toán và nghiệm thu Zalo/SMS thật.

## Phân công

| Task | Người | Việc cần làm và tiêu chí bàn giao |
|---|---|---|
| **1. Backend + Gemini** | Người 1 | Tích hợp Gemini qua `OrderMessageParser` và chọn làm bộ phân tích mặc định khi chạy ứng dụng. Đọc `GEMINI_API_KEY` từ cấu hình backend. Kiểm tra tin thiếu giờ giao, sản phẩm mơ hồ, dữ liệu sai và timeout. Bàn giao cấu hình và kết quả kiểm thử với Gemini thật. |
| **2. Website Chat + thanh toán** | Người 2 | Dùng hai tài khoản để kiểm tra quyền truy cập nháp, sửa sản phẩm và thông tin giao, hủy và xác nhận lặp. Hiển thị QR, mã thanh toán và trạng thái từ backend ở trang chi tiết đơn. Nghiệm thu luồng chat với Gemini và thanh toán với SePay Test Mode. Bàn giao ảnh hoặc video cho thấy một đơn được tạo, kho được giữ một lần và trạng thái thanh toán cập nhật đúng. |
| **3. Zalo OA + xác minh điện thoại** | Người 3 | Chuẩn bị OA, quyền gửi tin Tư vấn và Twilio Verify. Đăng ký webhook HTTPS và kiểm thử người dùng chưa liên kết, xác minh OTP, liên kết hồ sơ theo số đã xác minh và xác nhận đơn. Bàn giao kết quả thử trên Zalo thật, gồm ca gửi lại webhook không phát sinh đơn trùng. |
| **4. SePay** | Người 4 | Tạo mã thanh toán sau khi khách xác nhận đơn `MESSAGE`. Xác thực webhook, đối chiếu tài khoản nhận, chiều tiền vào, mã thanh toán và số tiền còn phải thu. Ghi nhận `BANK_TRANSFER` đúng một lần theo mã giao dịch SePay qua nghiệp vụ [thanh toán và công nợ](PAYMENTS_RECEIVABLES.md). Chuyển giao dịch sai mã, thiếu hoặc thừa tiền sang đối soát thủ công. Bàn giao API cho Task 2 và kết quả SePay Test Mode. |

Task 1, Task 3 và Task 4 có thể làm song song. Task 2 và Task 3 phối hợp với Task 1 để nghiệm thu Gemini trên Website Chat và Zalo. Task 2 phối hợp với Task 4 để thử thanh toán trên SePay Test Mode.

## Tra nhanh khi chạy và nghiệm thu

- **Website Chat** mở tại `/shop/chat` với tài khoản CUSTOMER. Ví dụ `Đặt 2 Aquafina 500ml, người nhận: Lan, 0901234567, địa chỉ: 12 Lê Lợi, phường: Bến Thành, 2026-12-20 09:00-11:00`. Dùng tên sản phẩm trong danh mục và ngày giao phù hợp lúc thử. Nếu chỉ gửi ngày, có thể nhắn tiếp khung giờ.
- **Ngữ cảnh gửi cho Gemini** gồm danh mục đang bán, sản phẩm và số lượng trong nháp, câu hỏi đang chờ và tin cửa hàng gửi gần nhất trong 24 giờ, để hiểu câu trả lời ngắn như `loại 500ml`. Không gửi tên, số điện thoại hay địa chỉ đã lưu trong nháp. Backend chỉ nhận sản phẩm có trong danh mục và vẫn hỏi lại khi khách nói chưa rõ loại.
- **Câu hỏi của khách** về loại nước, thương hiệu và giá sản phẩm được trả lời từ danh mục đang bán. Gemini chỉ nhận ra chủ đề, không tự viết câu trả lời. Câu hỏi khác như phí giao, giờ mở cửa nhận câu hướng dẫn chung.
- **Đơn nháp** hết hạn sau 24 giờ. `OrderService` chỉ tạo đơn và giữ kho sau khi khách xác nhận. Thiếu hàng làm transaction hoàn tác và khách vẫn có thể sửa nháp.
- **Zalo OA** gửi `user_send_text` tới `POST /api/v1/message-orders/zalo/webhook`. Backend kiểm tra `X-ZEvent-Signature` và chống trùng theo `message.msg_id`. Lệnh khách có thể dùng gồm `Xem nháp`, `Sửa sản phẩm: 3 Aquafina 500ml`, `Xác nhận` và `Hủy`. Xác minh số điện thoại bằng `Xác minh <số điện thoại>`, sau đó `Xác minh <số điện thoại> <mã>`. [Tài liệu webhook Zalo OA](https://stc-developers.zdn.vn/docs/v2/official-account/webhook/tin-nhan/su-kien-nguoi-dung-gui-tin-nhan)
- **SePay** kiểm thử đúng mã, sai mã, sai chữ ký, sai số tiền và callback lặp trong Test Mode. [Webhook SePay](https://docs.sepay.vn/tich-hop-webhooks.html) · [SePay Test Mode](https://docs.sepay.vn/test-mode.html)

### API Website Chat

Các endpoint dưới đây dùng prefix `/api/v1/message-orders` và yêu cầu vai trò CUSTOMER.

| Method | Đường dẫn | Mục đích |
|---|---|---|
| POST, GET | `/messages` | Gửi tin hoặc lấy lịch sử |
| GET | `/drafts` | Liệt kê nháp |
| GET, PUT | `/drafts/{id}` | Xem hoặc sửa nháp |
| POST | `/drafts/{id}/confirm` | Xác nhận nháp READY với `updatedAt` và `subtotal` từ bản tóm tắt |
| POST | `/drafts/{id}/cancel` | Hủy nháp chưa xác nhận |

### Cấu hình tích hợp và kiểm thử

| Tích hợp | Biến môi trường và lưu ý |
|---|---|
| PostgreSQL test | `DB_URL`, `DB_USERNAME`, `DB_PASSWORD`. Kiểm tra Flyway `V40__message_to_order.sql` trên database độc lập. |
| Gemini | Cấu hình `GEMINI_API_KEY` trên backend để chạy parser Gemini sau khi Task 1 hoàn tất. |
| Zalo OA | `ZALO_OA_MODE=live`, `ZALO_OA_APP_SECRET`, `ZALO_OA_ACCESS_TOKEN`. Secret trống khiến webhook trả 503. Cần duy trì access token còn hạn. Tin phản hồi hiện được gửi một lần sau khi lưu. |
| SMS | `ZALO_PHONE_PROVIDER=twilio`, `ZALO_TWILIO_VERIFY_SERVICE_SID`, `ZALO_TWILIO_ACCOUNT_SID`, `ZALO_TWILIO_AUTH_TOKEN`. `ZALO_PHONE_VERIFICATION_MOCK_CODE` chỉ dùng để test mock ngoài profile `prod`. |
| SePay | Task 4 bàn giao tên biến cho secret webhook và cấu hình tài khoản Test Mode. |

Xem thêm [quy tắc làm việc nhóm](team-rules.md) khi chuẩn bị PR và review.
