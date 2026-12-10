# Đăng nhập bằng Google

## Quy tắc

- Chỉ dành cho **khách hàng** (vai trò `CUSTOMER`). Tài khoản nhân viên vẫn đăng nhập bằng email và mật khẩu do cửa hàng cấp; dùng Google thì trả 403.
- Đăng nhập lần đầu:
  - Đã có tài khoản khách cùng email (Google đã xác minh email): liên kết tài khoản Google vào tài khoản đó, đơn hàng và sổ địa chỉ giữ nguyên. Khách vẫn đăng nhập được bằng mật khẩu cũ.
  - Chưa có: tạo tài khoản khách mới (tên lấy từ Google, chưa có số điện thoại) và hồ sơ khách hàng đi kèm. Tài khoản này không có mật khẩu dùng được; khách muốn có mật khẩu thì dùng "Quên mật khẩu".
- Tài khoản chưa có số điện thoại: lần đặt đơn đầu tiên khách nhập số người nhận như thường; sau khi tạo đơn, backend lưu số đó vào hồ sơ (`customers.phone` và `users.phone`) để lần sau điền sẵn. Hồ sơ đã có số thì không đổi; số đã thuộc khách khác thì bỏ qua. Lỗi ở bước lưu số chỉ ghi log, đơn vẫn tạo thành công.
- Những lần sau tra theo mã tài khoản Google (`sub`, cột `users.google_subject`), nên khách đổi email bên Google vẫn vào đúng tài khoản.
- Từ chối khi: email Google chưa xác minh, tài khoản đã khóa (401), email đã liên kết với một tài khoản Google khác (409).
- Phiên giống đăng nhập mật khẩu: access token trong body và refresh token trong cookie HttpOnly `af_refresh`. Token Google sai hoặc hết hạn tính vào giới hạn đăng nhập sai theo IP.

## Luồng

1. Trang `/shop/account` gọi `GET /api/v1/auth/google`. Đã cấu hình thì hiện nút chính thức của Google (Google Identity Services, cửa sổ popup); chưa cấu hình thì nút cũ báo "Cửa hàng chưa bật đăng nhập bằng Google".
2. Khách chọn tài khoản Google, trình duyệt nhận ID token (JWT do Google ký).
3. FE gửi `POST /api/v1/auth/google` với `{ "credential": "<ID token>" }`.
4. Backend kiểm tra chữ ký RS256 theo khóa công khai của Google (`https://www.googleapis.com/oauth2/v3/certs`), `iss` là Google, `aud` đúng Client ID và token còn hạn, rồi mở phiên.

| Method | Đường dẫn | Kết quả |
| --- | --- | --- |
| GET | `/api/v1/auth/google` | `{ "enabled": true, "clientId": "..." }` hoặc `{ "enabled": false }` |
| POST | `/api/v1/auth/google` | 200 như `/auth/login`; 400 thiếu token; 401 token sai/email chưa xác minh/tài khoản khóa; 403 tài khoản nhân viên; 409 email đã liên kết Google khác; 429 sai quá nhiều; 503 chưa cấu hình |

Migration `V42__google_login.sql` thêm cột `users.google_subject` (UNIQUE).

## Cấu hình

| Biến | Lưu ý |
| --- | --- |
| `GOOGLE_CLIENT_ID` | OAuth Client ID loại *Web application*. Để trống thì tắt đăng nhập Google. Chỉ backend cần biến này; FE lấy qua `GET /api/v1/auth/google`. |

Tạo Client ID trên [Google Cloud Console](https://console.cloud.google.com/apis/credentials):

1. **OAuth consent screen**: loại *External*, điền tên ứng dụng và email hỗ trợ. Khi ứng dụng ở chế độ *Testing*, chỉ các email trong *Test users* đăng nhập được.
2. **Credentials → Create credentials → OAuth client ID**, loại *Web application*.
3. **Authorized JavaScript origins**: thêm mọi địa chỉ mở trang web, ví dụ `http://localhost:5173`, `http://localhost` và tên miền thật (`https://...`). Không cần *Authorized redirect URIs* vì nút dùng popup.
4. Chép Client ID (`....apps.googleusercontent.com`) vào `GOOGLE_CLIENT_ID` của backend rồi khởi động lại backend.

Client ID không phải bí mật (trình duyệt nào cũng thấy), không cần Client Secret.

## Kiểm thử

- `GoogleTokenVerifierTest`: token ký bằng khóa thử; nhận token đúng, từ chối chữ ký giả, hết hạn, sai `aud`, sai `iss`.
- `GoogleLoginIntegrationTest` (PostgreSQL riêng): tạo tài khoản khách mới và dùng lại ở lần sau, liên kết khách có sẵn và vẫn đăng nhập mật khẩu được, từ chối nhân viên/khóa/email chưa xác minh/email đã liên kết, token giả, chưa cấu hình.
- FE: `GoogleSignInButton.test.tsx`, `ShopAccountPage.test.tsx`.
