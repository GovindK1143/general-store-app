-- MySQL 8, read only. No default database is needed. No credentials are returned.
-- Compare email after trimming and lowercasing. Preserve differences in accents.
WITH legacy AS (
    SELECT u.id, u.role,
           LOWER(TRIM(CONVERT(u.email USING utf8mb4))) COLLATE utf8mb4_bin AS email_key,
           CONVERT(u.role USING utf8mb4) COLLATE utf8mb4_bin AS role_key
    FROM users_db.users u
    WHERE u.role <> 'CUSTOMER'
), accounts AS (
    SELECT a.id, a.role, a.account_status,
           LOWER(TRIM(CONVERT(a.email USING utf8mb4))) COLLATE utf8mb4_bin AS email_key,
           CONVERT(a.role USING utf8mb4) COLLATE utf8mb4_bin AS role_key
    FROM employee_auth_db.employee_accounts a
)
SELECT u.id AS legacy_id, u.role AS legacy_role, e.employee_code, e.store_id,
       e.employee_account_id AS linked_id, a.id AS email_match_id,
       a.role AS matched_role, a.account_status, owner.employee_code AS email_owner_code,
       CASE
           WHEN u.email_key IS NULL OR u.email_key = '' THEN 'REVIEW EMAIL'
           WHEN e.employee_account_id IS NOT NULL AND NOT (e.employee_account_id <=> a.id)
               THEN 'REVIEW LINK AND EMAIL'
           WHEN a.id IS NOT NULL AND NOT (u.role_key <=> a.role_key)
               THEN 'ROLE MISMATCH'
           WHEN a.id IS NOT NULL AND NOT (a.account_status <=> 'ACTIVE')
               THEN 'CHECK ACCOUNT STATUS'
           WHEN owner.id IS NOT NULL AND NOT (owner.id <=> e.id)
               THEN 'ACCOUNT ON ANOTHER PROFILE'
           WHEN u.role = 'ADMIN' AND e.id IS NULL AND a.id IS NOT NULL
               THEN 'VERIFY ADMIN LOGIN'
           WHEN u.role = 'ADMIN' AND e.id IS NULL THEN 'ADMIN ACCOUNT REQUIRED'
           WHEN e.id IS NULL OR NOT (e.employment_status <=> 'ACTIVE')
               THEN 'REVIEW ASSIGNMENT'
           WHEN u.role = 'ADMIN' AND (e.designation <> 'SUPER_ADMIN' OR e.store_id IS NOT NULL)
               THEN 'REVIEW ADMIN PROFILE'
           WHEN u.role <> 'ADMIN' AND (e.store_id IS NULL OR NOT (s.status <=> 'ACTIVE'))
               THEN 'REVIEW STORE'
           WHEN (u.role = 'STORE_MANAGER' AND e.designation <> 'STORE_MANAGER')
             OR (u.role = 'STORE_EMPLOYEE' AND e.designation <> 'CASHIER')
               THEN 'REVIEW DESIGNATION'
           WHEN u.role = 'ADMIN' AND e.employee_account_id IS NULL THEN 'VERIFY ADMIN PROFILE LINK'
           WHEN a.id IS NULL THEN 'ACCOUNT REQUIRED'
           WHEN e.employee_account_id IS NULL THEN 'VERIFY BEFORE LINKING'
           ELSE 'LINK AND EMAIL MATCH'
       END AS migration_status
FROM legacy u
LEFT JOIN store_db.store_employees e ON e.user_id = u.id
LEFT JOIN store_db.stores s ON s.id = e.store_id
LEFT JOIN accounts a ON a.email_key = u.email_key
LEFT JOIN store_db.store_employees owner ON owner.employee_account_id = a.id
ORDER BY u.id, a.id, e.id;
