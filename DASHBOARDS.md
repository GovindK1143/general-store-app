# QuickMart dashboard rollout

Use `feat/role-dashboards` from the backend, POS and customer repositories together. This backend branch includes the inventory expiry fix and the POS branch includes checkout recovery. The existing gateway routes and config repository can stay in place.

## Identity and access

| Sign-in | Role | Destination | Scope |
| --- | --- | --- | --- |
| Customer app, `/auth/login` | CUSTOMER | `/home` | Own profile, cart and online orders |
| POS, `/employee-auth/login` | ADMIN | `/admin` | All stores, online and in-store, including unallocated online orders |
| POS, `/employee-auth/login` | STORE_MANAGER | `/manager` | Active assigned store, its online orders, POS sales, employees, inventory and shift reports |
| POS, `/employee-auth/login` | STORE_EMPLOYEE with CASHIER designation | `/cashier` | Own POS sales and shifts in the assigned store |

The existing ADMIN role represents Super Admin. Keep credentials in `employee_auth_db.employee_accounts`, linked by `employee_account_id` to the employment and store profile in `store_db.store_employees`. Register new staff through the POS employee directory. The customer service issues customer sessions only. A legacy customer-app admin bookmark sends visitors to the POS login without forwarding credentials.

## Read-only identity check

From the MySQL command line run `SOURCE D:/QuickMart/Backend/database/dashboard/00_staff_preflight.sql;` before any writes. Adjust the path if needed. It returns one row per legacy staff identity under the expected unique mappings. Compare the row count with `SELECT COUNT(*) FROM users_db.users WHERE role <> 'CUSTOMER';`. Investigate missing or repeated IDs. Accounts with only an employee ID are outside that legacy count.

Compare `linked_id` with `email_match_id`. Resolve every conflict, including an email already owned by another profile, before migrating. An account-required result is a candidate for review. Check its store, role, and sign-in eligibility. Leave existing employee accounts and their passwords intact. Do not infer identity from matching numeric IDs or a shared store. Rerun the check after the account migration and verify sign-in before considering retirement.

The scripts explicitly compare role text and normalized emails in utf8mb4 using the same binary collation. This accommodates databases using different utf8mb4 defaults without changing table definitions. A difference in accents still requires review.

## Deployment order

1. Back up all schemas. Test on a restored copy first. Pause staff changes and finish or record pending checkouts before cutover. Keep the existing POS, inventory, employee and store schema migrations in place. The dashboard uses MySQL 8 views on the shared server configured for QuickMart. Verify all schema names first, especially `users_db`, `order_db` and `payment_db`.
2. From a MySQL client session with the backend repository as working directory, run `SOURCE database/dashboard/01_reporting.sql;`. This adds the nullable online payment method, restricted reporting views, and shift and confirmation ledgers. Use a durable view owner with access to the selected columns. Grant the POS service SELECT on the views and read/write access to its new tables, keeping credential tables private. No application runs staff migration or archiving on startup.
3. Run `SOURCE database/dashboard/02_employee_accounts.sql;` in a fresh interactive session. Inspect the result in that same session. Use `ROLLBACK;` on any mismatch or unexpected change. Use `COMMIT;` only for verified account creation and mappings. This reuses compatible bcrypt hashes for new accounts. Existing employee passwords win. Verify each admin, manager and cashier can sign in through Employee Auth and has the correct assignment. Resolve duplicate emails, inactive accounts, incompatible hashes and missing assignments individually. IDs in the two account databases are independent.
4. Set `QM_EMPLOYEE_JWT_SECRET` on **product-service and inventory-service** to the existing Employee Auth signing key, using the same secret source as pos-service. Alternatively supply `employee-auth.jwt.secret` through the config server. Set matching `employee-auth.jwt.issuer` and `employee-auth.jwt.audience` if different from `http://localhost:8090` and `quickmart-employee`. Keep the customer key separate. Expire legacy staff sessions and invalidate stale auth cache entries before accepting traffic. Never put signing keys into React or source control.
5. Configure `SPRING_KAFKA_BOOTSTRAP_SERVERS` for pos-service if Kafka is outside localhost:9092. Defaults listen to `quickmart.inventory.events` and `payment.status.topic`. Set `quickmart.dashboard.kafka=false` when running without Kafka. POS writes also invalidate after database commit. The authenticated `/pos/dashboard/events` stream sends refresh signals only. Preserve streaming and disable proxy buffering on that route. Browsers reconcile every 25 seconds and on focus.
6. Start the usual infrastructure and restart the affected auth, cart, order, inventory, product and POS services. Keep employee-auth, user, payment, store, gateway and discovery services available. Run `npm ci` then `npm run dev` in each frontend. Set `VITE_API_BASE_URL` to the gateway and customer `VITE_EMPLOYEE_PORTAL_URL` to the employee sign-in URL when deploying off localhost. Sign in again after this change. Employee sessions are per browser tab.
7. Optional final cleanup after independent verification and backup. In a reviewed copy of `database/dashboard/03_retire_staff.sql` insert the approved legacy and employee ID pairs where indicated. There is no default selection. Run it with writes paused, review the affected IDs and remaining accounts, then explicitly commit or roll back. The script archives the original rows in the employee database. Restrict access to that archive because it includes password hashes. Accounts with customer addresses, carts, orders, payments or POS history stay in place for manual reconciliation. Preserve referenced IDs and resolve dual-use identities before retiring them. Never delete historical sales or change order owners as a shortcut.

## Reading the numbers

- Reporting days use Asia/Kolkata with an inclusive end date. This matches the three Indian stores. Existing POS records are UTC. Online order and payment timestamps are local. Keep the service JVM time zones consistent with those conventions. Custom periods support up to 93 days.
- POS revenue requires a completed bill, successful payment and successful stock deduction. An outstanding paid bill counts once in collections and is highlighted for follow-up. Completion after retry affects sales on the completion date. A failed or cancelled order is excluded from completed sales. Confirmed online orders use the successful payment date or the order date when payment history is missing. The fulfillment store determines attribution. Missing methods are shown as Unknown. A selected online method is carried through the existing checkout flow. It is not independent evidence of processor settlement.
- The cashier opens a shift with a counted float. For compatibility a first payment without an open shift creates a zero-opening shift. The first successful payment attaches to one shift, even during inventory recovery. Prior historical payments are never attributed to a new shift. Expected cash equals opening cash plus net cash tender after change, plus cash in, minus cash out and recorded cash refunds. UPI and card are separate. Closing variance equals counted minus expected. Closing reports include full shifts overlapping the selected dates.
- Managers in scope and Super Admin can record an **already confirmed full refund** with a unique reference from order details. Cash payouts require the original cashier's open drawer and sufficient funds. This is a reporting entry only. It does not initiate bank transfers, issue partial refunds, restock goods or change the original invoice. No automated refund provider is assumed.
- Reports offer an Excel workbook and a print layout for Save as PDF. The cashier receipt still uses the separate 80 mm layout.

## Acceptance checks

- Use a customer and each of the three employee roles. Verify cross-portal login denial. Verify roles and actual store assignment with `GET /pos/context` for non-admin staff. A manager requesting another store and a cashier requesting another account must receive 403. An out-of-scope order in the dashboard detail route should return 404 or 403.
- Open a test shift at ₹100. With one ₹110 cash sale paid using ₹150, the drawer should show ₹210. Retry the same sale and verify no additional payment. Confirm card and UPI do not increase cash. Close at ₹210 and check zero variance.
- Compare POS, online and all channels, then change the store and date. Compare a manager's totals with the matching Super Admin store. Check a low-stock change in a second tab. Verify that a refund is counted on the confirmation day and a duplicate confirmation cannot be recorded.
- Run `mvn test` for the changed modules with the test configuration and infrastructure available. Standalone tests include `DashboardTest`, `PosSaleOwnershipTest` and `CustomerLoginTest`. Run `npm run lint` and `npm run build` in both clients.
