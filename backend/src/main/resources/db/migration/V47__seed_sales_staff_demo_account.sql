-- One dedicated demo sales account for production staff-screen access.
INSERT INTO users (role_id, full_name, email, password_hash, status)
SELECT roles.id,
       'Nhân viên bán hàng demo',
       'aquaflow.staff.demo@example.com',
       '$2a$10$zJDlCZzh/ERdYJDcqwtKneGOIouJ6338f7Oby5oZuF0DsDmy1RZSq',
       'ACTIVE'
FROM roles
WHERE roles.code = 'SALES_STAFF'
ON CONFLICT DO NOTHING;
