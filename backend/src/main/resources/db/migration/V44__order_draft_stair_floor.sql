-- Đơn chat tính phí giao như đơn web: bản nháp lưu số tầng đi thang bộ (0 = không đi thang bộ).
ALTER TABLE order_drafts ADD COLUMN stair_floor INTEGER NOT NULL DEFAULT 0;
ALTER TABLE order_drafts ADD CONSTRAINT chk_order_drafts_stair_floor CHECK (stair_floor BETWEEN 0 AND 30);
