UPDATE users AS staff
SET email = 'mammuoico12345@gmail.com'
WHERE lower(staff.email) = lower('aquaflow.staff.demo@example.com')
  AND staff.role_id = (SELECT id FROM roles WHERE code = 'SALES_STAFF')
  AND NOT EXISTS (
      SELECT 1
      FROM users AS existing
      WHERE lower(existing.email) = lower('mammuoico12345@gmail.com')
  );
