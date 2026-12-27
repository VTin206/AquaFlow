UPDATE users AS staff
SET email = 'aquaflow.staff.demo@example.com'
WHERE lower(staff.email) = lower('mammuoico12345@gmail.com')
  AND staff.role_id = (SELECT id FROM roles WHERE code = 'SALES_STAFF')
  AND staff.full_name = 'Nhân viên bán hàng demo'
  AND NOT EXISTS (
      SELECT 1
      FROM users AS existing
      WHERE lower(existing.email) = lower('aquaflow.staff.demo@example.com')
  );
