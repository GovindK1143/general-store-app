-- Optional after login verification and backup. Explicit allow-list only. Existing staff with
-- purchase history need a reviewed customer identity conversion; leave their IDs intact here.
USE employee_auth_db;
CREATE TABLE IF NOT EXISTS employee_auth_db.legacy_staff_archive LIKE users_db.users;
-- Never inherit a previous run's approval list in a reused client connection.
DROP TEMPORARY TABLE IF EXISTS qm_approved_staff,qm_verified_staff;
CREATE TEMPORARY TABLE qm_approved_staff (legacy_id BIGINT PRIMARY KEY,employee_id BIGINT UNIQUE NOT NULL);
-- Insert reviewed pairs here, for example INSERT INTO qm_approved_staff VALUES (legacy_id,employee_id);
START TRANSACTION;
CREATE TEMPORARY TABLE qm_verified_staff AS
 SELECT u.id,a.id AS employee_id FROM qm_approved_staff v
 JOIN users_db.users u ON v.legacy_id=u.id
 JOIN employee_auth_db.employee_accounts a ON a.id=v.employee_id AND CONVERT(a.role USING utf8mb4) COLLATE utf8mb4_bin =
     CONVERT(u.role USING utf8mb4) COLLATE utf8mb4_bin
 AND LOWER(TRIM(CONVERT(a.email USING utf8mb4))) COLLATE utf8mb4_bin =
     LOWER(TRIM(CONVERT(u.email USING utf8mb4))) COLLATE utf8mb4_bin AND a.account_status='ACTIVE'
 LEFT JOIN store_db.store_employees e ON e.user_id=u.id
 WHERE u.role IN ('ADMIN','STORE_MANAGER','STORE_EMPLOYEE')
 AND ((u.role='ADMIN' AND e.id IS NULL) OR (e.employee_account_id=a.id AND e.employment_status='ACTIVE'
   AND ((u.role='ADMIN' AND e.designation='SUPER_ADMIN' AND e.store_id IS NULL)
     OR (u.role='STORE_MANAGER' AND e.designation='STORE_MANAGER' AND e.store_id IS NOT NULL)
     OR (u.role='STORE_EMPLOYEE' AND e.designation='CASHIER' AND e.store_id IS NOT NULL))))
 AND NOT EXISTS (SELECT 1 FROM order_db.orders o WHERE o.user_id=u.id)
 AND NOT EXISTS (SELECT 1 FROM payment_db.payments p WHERE p.user_id=u.id)
 AND NOT EXISTS (SELECT 1 FROM users_db.customer_addresses d WHERE d.user_id=u.id)
 AND NOT EXISTS (SELECT 1 FROM cart_db.carts c WHERE c.user_id=u.id)
 AND NOT EXISTS (SELECT 1 FROM pos_db.pos_transactions t WHERE t.customer_user_id=u.id OR t.employee_user_id=u.id);
INSERT INTO employee_auth_db.legacy_staff_archive SELECT u.* FROM users_db.users u JOIN qm_verified_staff v ON u.id=v.id;
UPDATE store_db.store_employees e JOIN qm_verified_staff v ON e.user_id=v.id AND e.employee_account_id=v.employee_id
 SET e.user_id=NULL,e.updated_at=UTC_TIMESTAMP(6);
DELETE u FROM users_db.users u JOIN qm_verified_staff v ON u.id=v.id JOIN employee_auth_db.legacy_staff_archive s
 ON s.id=u.id AND CONVERT(s.email USING utf8mb4) COLLATE utf8mb4_bin =
     CONVERT(u.email USING utf8mb4) COLLATE utf8mb4_bin
 AND CONVERT(s.role USING utf8mb4) COLLATE utf8mb4_bin =
     CONVERT(u.role USING utf8mb4) COLLATE utf8mb4_bin WHERE u.role<>'CUSTOMER';
SELECT * FROM qm_verified_staff;
SELECT id,email,role FROM users_db.users WHERE role<>'CUSTOMER';
-- COMMIT only if the exact requested accounts moved, otherwise ROLLBACK.
