-- Logo thương hiệu nhận cả ảnh chọn từ thiết bị (data URL, đã thu nhỏ ở giao diện), không chỉ đường dẫn ngắn.
ALTER TABLE brands ALTER COLUMN logo TYPE TEXT;
