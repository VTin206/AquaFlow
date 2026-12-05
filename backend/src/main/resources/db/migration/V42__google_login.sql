-- Đăng nhập bằng Google: mã định danh (sub) cố định của tài khoản Google đã liên kết với người dùng.
-- Email có thể đổi bên Google; sub thì không, nên đăng nhập lần sau tra theo sub.
ALTER TABLE users ADD COLUMN google_subject VARCHAR(255);
ALTER TABLE users ADD CONSTRAINT uq_users_google_subject UNIQUE (google_subject);
