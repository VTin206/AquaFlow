-- Chính sách bảo mật ở chân trang (/shop/policy/bao-mat). Sửa nội dung về sau ở trang quản lý Bài viết.
-- Cửa hàng đã tự tạo bài trùng đường dẫn thì giữ bài đó.
INSERT INTO shop_articles (kind, slug, title, summary, icon, body, published, published_on) VALUES
('POLICY', 'bao-mat', 'Chính sách bảo mật', 'AquaFlow thu thập và sử dụng thông tin của bạn như thế nào.', 'shield-check',
 $$## Thông tin thu thập
Họ tên, số điện thoại, email, địa chỉ giao hàng, lịch sử đơn hàng và tin nhắn bạn gửi khi đặt hàng qua chat. Nếu bạn chuyển khoản, cửa hàng lưu số tiền và nội dung giao dịch để đối soát.
Nếu bạn đăng nhập bằng Google, cửa hàng lưu tên, email và mã tài khoản Google của bạn; không lưu ảnh đại diện.
## Mục đích sử dụng
Tạo tài khoản, xử lý và giao đơn, liên hệ hỗ trợ, gửi mã xác nhận, email đặt lại mật khẩu và email thông tin đơn hàng.
## Gửi email qua Google
Cửa hàng dùng Gmail API chỉ để gửi email từ tài khoản Gmail của cửa hàng. Ứng dụng không đọc hộp thư của bạn.
## Chia sẻ thông tin
Cửa hàng không bán thông tin của bạn. Thông tin chỉ được chia sẻ với nhân viên bán hàng, nhân viên giao hàng và nhà cung cấp hạ tầng (Google, Railway, Supabase) ở mức cần thiết.
Tin nhắn đặt hàng qua chat được gửi tới Google Gemini để nhận ra sản phẩm và thông tin giao hàng.
## Quyền của bạn
Bạn có thể yêu cầu xem, sửa hoặc xóa thông tin qua hotline 0378 786 152 hoặc email minhtrong1079@gmail.com.
Cập nhật: 29/12/2026$$,
 TRUE, NULL)
ON CONFLICT (slug) DO NOTHING;
