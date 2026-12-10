-- Số tầng đi thang bộ khách khai khi đặt đơn web giao tận nơi. Trước đây chỉ ghi vào ghi chú ("Số tầng đi thang bộ: N"),
-- nên sửa đơn không tính lại được phí giao. NULL: đơn không phải web giao tận nơi, hoặc đơn cũ không đọc được số tầng
-- (khi sửa, đơn này giữ nguyên phí giao cũ).
ALTER TABLE orders ADD COLUMN stair_floor INTEGER;
ALTER TABLE orders ADD CONSTRAINT chk_orders_stair_floor CHECK (stair_floor IS NULL OR stair_floor BETWEEN 0 AND 30);

-- Điền cho đơn web cũ từ dòng ghi chú do hệ thống tự thêm; chỉ nhận 1-2 chữ số trong khoảng hợp lệ.
UPDATE orders
SET stair_floor = (substring(note FROM 'Số tầng đi thang bộ: ([0-9]{1,2})'))::INTEGER
WHERE channel = 'WEB'
  AND fulfillment_type = 'DELIVERY'
  AND note ~ 'Số tầng đi thang bộ: [0-9]{1,2}([^0-9]|$)'
  AND (substring(note FROM 'Số tầng đi thang bộ: ([0-9]{1,2})'))::INT <= 30;
