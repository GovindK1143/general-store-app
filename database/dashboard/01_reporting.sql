-- Apply as a controlled migration account on the shared QuickMart MySQL 8 server.
-- order-service also maps this nullable field. Existing rows remain unknown.
SET @ddl = IF(EXISTS(SELECT 1 FROM information_schema.columns WHERE table_schema='order_db'
 AND table_name='orders' AND column_name='payment_method'),'SELECT 1',
 'ALTER TABLE order_db.orders ADD COLUMN payment_method VARCHAR(20) NULL');
PREPARE qm_migration FROM @ddl;
EXECUTE qm_migration;
DEALLOCATE PREPARE qm_migration;

USE pos_db;
CREATE OR REPLACE SQL SECURITY DEFINER VIEW qm_stores AS
 SELECT id,store_code,store_name,status FROM store_db.stores;
CREATE OR REPLACE SQL SECURITY DEFINER VIEW qm_people AS
 SELECT a.id,a.name,a.role,a.account_status,e.store_id,e.designation,e.employee_code,e.employment_status
 FROM employee_auth_db.employee_accounts a LEFT JOIN store_db.store_employees e ON e.employee_account_id=a.id;
CREATE OR REPLACE SQL SECURITY DEFINER VIEW qm_team AS
 SELECT e.employee_account_id AS id,COALESCE(CONVERT(a.name USING utf8mb4) COLLATE utf8mb4_bin,
          CONVERT(e.employee_code USING utf8mb4) COLLATE utf8mb4_bin) AS name,a.account_status,
 e.store_id,e.designation,e.employee_code,e.employment_status
 FROM store_db.store_employees e LEFT JOIN employee_auth_db.employee_accounts a ON a.id=e.employee_account_id;
CREATE OR REPLACE SQL SECURITY DEFINER VIEW qm_customers AS
 SELECT id,name,email FROM users_db.users WHERE role='CUSTOMER';
CREATE OR REPLACE SQL SECURITY DEFINER VIEW qm_stock AS
 SELECT i.store_id,i.product_id,p.name,p.sku,i.on_hand_quantity,i.reserved_quantity,
 i.available_quantity,i.low_stock_threshold,i.version
 FROM inventory_db.store_inventory i JOIN product_db.products p ON p.id=i.product_id WHERE p.active=1;
CREATE OR REPLACE SQL SECURITY DEFINER VIEW qm_online AS
 SELECT o.id,o.fulfillment_store_id AS store_id,o.user_id,o.order_status,o.payment_status,
 o.order_date,o.payment_method,CAST(o.total_amount AS DECIMAL(16,2)) AS total_amount,
 o.delivery_fee,p.transaction_id,
 CASE WHEN p.payment_status='SUCCESS' THEN p.payment_date END AS paid_at
 FROM order_db.orders o LEFT JOIN payment_db.payments p ON p.order_id=o.id;
CREATE OR REPLACE SQL SECURITY DEFINER VIEW qm_online_lines AS
 SELECT order_id,product_name,quantity,unit_price,subtotal FROM order_db.order_items;

-- All shifts, adjustments and refund confirmations use UTC DATETIME.
CREATE TABLE IF NOT EXISTS qm_drawer_owners (
 account_id BIGINT PRIMARY KEY
);
CREATE TABLE IF NOT EXISTS qm_shifts (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, account_id BIGINT NOT NULL, store_id BIGINT NOT NULL,
 opening DECIMAL(14,2) NOT NULL, opened_at DATETIME(6) NOT NULL,
 closed_at DATETIME(6), counted DECIMAL(14,2), expected DECIMAL(14,2),
 active_account BIGINT GENERATED ALWAYS AS (IF(closed_at IS NULL,account_id,NULL)) STORED,
 UNIQUE KEY one_open_shift(active_account), KEY shift_owner(account_id,store_id,opened_at),
 CHECK (opening>=0 AND (counted IS NULL OR counted>=0))
);
CREATE TABLE IF NOT EXISTS qm_shift_payments (
 sale_id BIGINT PRIMARY KEY, shift_id BIGINT NOT NULL, method VARCHAR(20) NOT NULL,
 amount DECIMAL(14,2) NOT NULL, FOREIGN KEY(shift_id) REFERENCES qm_shifts(id)
);
CREATE TABLE IF NOT EXISTS qm_cash_movements (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, shift_id BIGINT NOT NULL, delta DECIMAL(14,2) NOT NULL,
 reason VARCHAR(180) NOT NULL, request_key VARCHAR(64) NOT NULL, recorded_at DATETIME(6) NOT NULL,
 UNIQUE KEY movement_retry(shift_id, request_key), FOREIGN KEY(shift_id) REFERENCES qm_shifts(id)
);
-- An explicit confirmation ledger, never an instruction to send money.
CREATE TABLE IF NOT EXISTS qm_refunds (
 id BIGINT PRIMARY KEY AUTO_INCREMENT, channel VARCHAR(8) NOT NULL, sale_id BIGINT NOT NULL,
 confirmation_ref VARCHAR(100) NOT NULL UNIQUE, amount DECIMAL(14,2) NOT NULL,
 confirmed_at DATETIME(6) NOT NULL, confirmed_by BIGINT NOT NULL, shift_id BIGINT,
 UNIQUE KEY one_full_refund(channel,sale_id), FOREIGN KEY(shift_id) REFERENCES qm_shifts(id),
 CHECK (amount>0)
);
