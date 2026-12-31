-- Run 00_staff_preflight.sql first. Resolve conflicts before continuing.
-- Run with legacy staff writes paused. Review the output BEFORE committing.
-- Match explicit legacy links and normalized email. Never equate the two ID spaces.
START TRANSACTION;
INSERT INTO employee_auth_db.employee_accounts (name,email,password,role,account_status,created_at,updated_at)
 SELECT u.name,LOWER(TRIM(u.email)),u.password,u.role,'ACTIVE',UTC_TIMESTAMP(6),UTC_TIMESTAMP(6)
 FROM users_db.users u LEFT JOIN store_db.store_employees e ON e.user_id=u.id
 WHERE u.role IN ('ADMIN','STORE_MANAGER','STORE_EMPLOYEE')
 AND u.email IS NOT NULL AND TRIM(u.email)<>'' AND u.password LIKE '$2%' AND LENGTH(u.password)=60
 AND e.employee_account_id IS NULL
 AND ((u.role='ADMIN' AND (e.id IS NULL OR (e.designation='SUPER_ADMIN'
      AND e.store_id IS NULL AND e.employment_status='ACTIVE'))) OR (e.employment_status='ACTIVE' AND e.store_id IS NOT NULL AND
   ((u.role='STORE_MANAGER' AND e.designation='STORE_MANAGER') OR
    (u.role='STORE_EMPLOYEE' AND e.designation='CASHIER'))))
 AND NOT EXISTS (SELECT 1 FROM employee_auth_db.employee_accounts a WHERE LOWER(TRIM(CONVERT(a.email USING utf8mb4))) COLLATE utf8mb4_bin =
     LOWER(TRIM(CONVERT(u.email USING utf8mb4))) COLLATE utf8mb4_bin);

-- An unlinked Super Admin profile must be verified and linked through Store Service.
UPDATE store_db.store_employees e JOIN users_db.users u ON u.id=e.user_id
 JOIN employee_auth_db.employee_accounts a ON LOWER(TRIM(CONVERT(a.email USING utf8mb4))) COLLATE utf8mb4_bin =
     LOWER(TRIM(CONVERT(u.email USING utf8mb4))) COLLATE utf8mb4_bin AND CONVERT(u.role USING utf8mb4) COLLATE utf8mb4_bin =
     CONVERT(a.role USING utf8mb4) COLLATE utf8mb4_bin
 LEFT JOIN store_db.store_employees assigned ON assigned.employee_account_id=a.id
 SET e.employee_account_id=a.id,e.updated_at=UTC_TIMESTAMP(6)
 WHERE e.employee_account_id IS NULL AND assigned.id IS NULL AND a.account_status='ACTIVE'
 AND e.employment_status='ACTIVE' AND e.store_id IS NOT NULL
 AND ((u.role='STORE_MANAGER' AND e.designation='STORE_MANAGER')
   OR (u.role='STORE_EMPLOYEE' AND e.designation='CASHIER'));

SELECT u.id AS legacy_id,u.email,u.role,a.id AS employee_id,e.store_id,e.employee_code,
 CASE WHEN a.id IS NULL OR NOT (CONVERT(a.role USING utf8mb4) COLLATE utf8mb4_bin <=>
     CONVERT(u.role USING utf8mb4) COLLATE utf8mb4_bin) OR a.account_status<>'ACTIVE' THEN 'REVIEW ACCOUNT'
 WHEN e.employee_account_id IS NOT NULL AND e.employee_account_id<>a.id THEN 'REVIEW COLLISION'
 WHEN u.role='ADMIN' AND (e.id IS NULL OR (e.employee_account_id=a.id AND e.designation='SUPER_ADMIN'
      AND e.store_id IS NULL AND e.employment_status='ACTIVE')) THEN 'VERIFY ADMIN LOGIN'
 WHEN e.employee_account_id=a.id AND e.employment_status='ACTIVE' AND e.store_id IS NOT NULL
 AND ((u.role='STORE_MANAGER' AND e.designation='STORE_MANAGER') OR
 (u.role='STORE_EMPLOYEE' AND e.designation='CASHIER')) THEN 'VERIFY STORE AND LOGIN'
 ELSE 'REVIEW ASSIGNMENT' END AS action_required
 FROM users_db.users u LEFT JOIN employee_auth_db.employee_accounts a ON LOWER(TRIM(CONVERT(a.email USING utf8mb4))) COLLATE utf8mb4_bin =
     LOWER(TRIM(CONVERT(u.email USING utf8mb4))) COLLATE utf8mb4_bin
 LEFT JOIN store_db.store_employees e ON e.user_id=u.id WHERE u.role<>'CUSTOMER';
-- In this same session, COMMIT after review or ROLLBACK. Never overwrite a current employee password.
