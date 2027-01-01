# Backend status

## Completed and merged
- Spring Boot API foundation, PostgreSQL configuration, and Flyway schema.
- Public menu reads and customer order submission/receipt lookup.
- One-time loopback-only first Manager setup, session authentication, CSRF, and BCrypt password hashing.
- Manager staff-account APIs with live database authorization checks and lockout safeguards.
- Manager menu category/item administration, validation, availability, and public-menu filtering.
- Staff order lifecycle and kitchen queue: oldest-first queue, status filtering, server-enforced transitions, cancellation rules, and PostgreSQL integration tests.
- Credentialed CORS support for the configured frontend origin across `/api/**` and Spring Security `/login` and `/logout`, including CSRF preflight headers (PR #7; CI passed and merged).
- Persistent table service workflow (PR #9; CI passed and merged): Flyway V5 table storage, case-insensitive unique labels, seat limits, authenticated staff list/create/status endpoints, and AVAILABLE/OCCUPIED/RESERVED states.
- Dine-in table assignment (PR #12; CI passed and merged): Flyway V7 order-to-table reference, active dine-in assignment endpoint, automatic OCCUPIED state on assignment, and server-side protection against releasing/reserving tables with active assigned orders.
- Staff operations dashboard (PR #10; CI passed and merged): protected `GET /api/v1/staff/dashboard` with database-aggregated UTC-day orders, completed order value, active queue, all-time status counts, table/seat occupancy, and six recent orders.
- Café profile settings (PR #13; CI passed and merged): Flyway V8 singleton profile row with safe defaults; public `GET /api/v1/system/profile`; Manager-only `GET/PUT /api/v1/staff/settings`; validation and PostgreSQL integration tests.

## Deployment constraint
Keep `/api/v1/setup/**` blocked at public proxies. Initial setup must be performed from loopback or through an SSH local port-forward. Set `CORS_ALLOWED_ORIGINS` to the exact frontend origin; `application.yml` maps it to `app.cors.allowed-origins`. Never use a wildcard with credentials.

- Staff operations dashboard (`GET /api/v1/staff/dashboard`) provides UTC-day order totals, completed order value, active queue, status breakdown, table/seat occupancy, and the six most recent orders for active STAFF/MANAGER sessions. Dashboard totals use database aggregation rather than loading the full order history.
- Public café profile reads expose only display name, tagline, optional public contact details, and update timestamp. Profile writes require Manager authorization and CSRF.

## SQLite migration (merged)
- Backend PR #14 merged the fresh-install SQLite baseline and Windows file database configuration. Existing PostgreSQL data is intentionally not imported.
- A fresh-install SQLite baseline is being added for the complete current schema through the café profile, table assignments, and order timestamps. Existing PostgreSQL migrations are retained but are not used by the SQLite configuration.
- Windows default file: `C:\\ProgramData\\AICafe\\Data\\ai-cafe.db`; startup creates the parent directory, and SQLite creates the file. `AICAFE_DB_PATH` overrides the full path.
- The SQLite cutover intentionally starts empty; no PostgreSQL data import or PostgreSQL database changes are part of this work.
- Integration tests are being moved to SQLite and the CI PostgreSQL service is being removed.

## Customer and staff ordering enhancement (merged; backend PR #15 and frontend PR #35; CI passed)
- Manager-controlled `allow_customer_orders` setting: anonymous customer submissions can be switched off, while active Staff and Managers can always submit.
- Public dine-in submissions must include an available table ID; the server validates the table and marks it occupied.
- When a dine-in order is cancelled or completed, its table is automatically returned to AVAILABLE only when no other active order is assigned to it; this runs in the same transaction as the order status update.
- Public available-table read endpoint supports the customer checkout selector.
- Staff order entry uses the same POST /api/v1/orders endpoint and shared order queue.
- Fresh SQLite schema receives the V2 setting migration; the PostgreSQL migration history also has V9 for compatibility.
- Customer receipt lookup remains by opaque public UUID; the frontend persists the active UUID locally and polls its status.

## Next
1. Run backend integration tests and CI for the ordering-control branch.
2. Review and merge only after CI passes.
3. Prepare the Windows data-directory ACL for the account that will run the backend; use the provided PowerShell helper for a ProgramData installation.
4. Back up the old PostgreSQL database separately before retiring it; it remains untouched by this code change.
5. Deploy the SQLite build on Windows only after explicit production approval; verify setup, customer/staff orders, tables, dashboard, and Settings.
6. Add backup/restore, session secret rotation, and production deployment documentation.


## Payment-at-completion refactor (in progress on feature/payment-at-order-completion)
- Payment confirmation is being moved into the existing `PATCH /staff/orders/{publicId}/status` completion request. No new order status is introduced.
- Completing requires an explicit `payment.paid` decision. When paid, the request also supplies tender method and amount; when unpaid, the order completes and remains `UNPAID` for manager follow-up.
- Initial tender support records one full tender as CASH, CARD (external terminal), or OTHER. Partial and split tenders are deferred until the append-only tender ledger is designed.
- The separate `PATCH /staff/orders/{publicId}/payment` endpoint is removed from this branch so payment is not a separate staff workflow.
- Existing persisted payment columns and SQLite/PostgreSQL migrations remain compatible; no schema migration is required for this interaction change.
- Integration tests cover paid completion, unpaid completion, required explicit confirmation, full-total validation, and the customer receipt payment fields.
- This is bookkeeping for payments collected outside the app. No gateway, card processing, card credentials, or bank integration exists.
- Do not merge until backend CI passes and the frontend contract is verified.


## Current session handoff — 2026-12-29

- The payment-at-completion refactor is merged in backend PR #18 and frontend PR #41. The Complete action now explicitly records paid/unpaid and, when paid, one full tender (CASH, external CARD terminal, or OTHER). Split/partial tender support remains future work.
- CI for both PR head commits was checked and completed successfully.
- The previous "payment-at-completion refactor (in progress)" text above is historical and superseded by the merged implementation.
- Next cross-cutting implementation: secure trusted-terminal authorization for the staff workspace. The current sign-in form and Spring Security form-login session remain active; no trusted-terminal code has been merged yet.
- A backend architecture decision is being documented before implementation because revocation, session precedence, and account identity must be correct. Staff APIs must remain protected; no public staff endpoints.
- No production deployment or server changes are authorized by this work.


## Trusted staff terminal authorization (implementation in progress)
- Branch: `feature/trusted-staff-terminal`.
- Added Manager-authorized enrollment that assigns the workstation to an existing active STAFF or MANAGER account.
- Terminal credential is 256-bit random; only its SHA-256 hash is stored. Raw credential is issued only as an HttpOnly, SameSite=Lax cookie scoped to `/api/v1/staff`.
- Enrollment invalidates the Manager's pre-existing HTTP session so it cannot remain as a fallback after the terminal cookie is removed.
- Terminal authentication runs before authorization. A present invalid/expired/revoked cookie fails closed with 401; it never falls back to a session. Assigned account active state and role are checked on each request.
- Manager list/revoke APIs, current-terminal status, explicit server-side terminal logout, 30-day expiry, SQLite V4 and PostgreSQL V11 migrations have been added.
- CSRF and existing exact-origin credentialed CORS remain enabled; no staff route is made public.
- Integration tests cover anonymous/STAFF denial, named account identity, hashed credential, role-scoped access, immediate revocation, deactivation and expiry.
- Backend CI for the latest implementation commit passed. Final review and merge are pending; then implement the Manager terminal UI and silent staff-workspace bootstrap in the frontend.
- For HTTPS behind a TLS-terminating proxy, configure `STAFF_TERMINAL_COOKIE_SECURE=true`; no production server configuration was changed.


## Trusted staff terminal backend — merged 2026-12-29
- Backend PR #20 merged to main as `e0be9f9b27cac3997f6af68924c7c5af0f5b63bf`; latest PR CI run #117 passed.
- Manager-authorized enrollment assigns a terminal to an existing active STAFF or MANAGER account. The 256-bit credential is issued only in an HttpOnly SameSite=Lax cookie scoped to `/api/v1/staff`; only SHA-256 hash is stored.
- Manager list/revoke APIs, current-terminal status, explicit server-side terminal logout, 30-day expiry, SQLite V4 and PostgreSQL V11 migrations are merged.
- Invalid, expired, revoked, deactivated-account terminal credentials fail closed on the next staff request. Enrollment invalidates the Manager's pre-existing HTTP session; staff routes remain protected and CSRF/CORS controls remain active.
- Frontend Manager controls and silent staff-workspace startup are the remaining part of this feature. Do not treat the whole terminal workflow as complete until frontend PR and browser verification pass.
- HTTPS behind a TLS-terminating proxy requires `STAFF_TERMINAL_COOKIE_SECURE=true`. No production server or deployment was changed.


## Trusted staff terminal feature — frontend merged
- Frontend PR #43 merged to main as `ee882bed791ce42e2c5b818e56f09e1f29c51628`; Frontend CI run #121 passed.
- Manager UI for workstation assignment, terminal inventory and revocation is merged. Frontend verifies the assigned identity after enrollment, then routes to Orders.
- The protected staff workspace silently opens when the browser presents a valid HttpOnly terminal cookie. Explicit sign-out revokes the terminal credential and ends any remaining Spring session.
- Full feature is implemented in both repositories. Real browser end-to-end testing against the locally running SQLite backend remains outstanding; no production server was changed.


## Current implementation — daily sales and Manager closeout
- Branch: `feature/daily-sales-closeout`.
- Implemented a Manager-only daily summary and one café-wide closeout per business date/time zone.
- Business-day boundaries are calculated from an explicit IANA time zone and local midnight, including DST changes. Sales are attributed by the order completion timestamp (`updated_at`), not order placement.
- Summary separates gross completed sales, paid/unpaid order counts, cash/card/other recorded tenders, and unpaid balance. No unsupported discounts, refunds, tax, tips, expenses, inventory, labor, COGS or profit values are fabricated.
- Manager opens a daily cash session with opening float, then closes it with counted cash and externally reported card-terminal batch total. Server computes expected cash and cash/card variances; variance reason is mandatory when non-zero.
- Closeout snapshots are immutable and unique by business date/time zone. This first increment assumes one café-wide till, not multiple tills.
- SQLite V5 and PostgreSQL V12 migrations, manager-only API, integration tests (including daylight-saving boundaries, tender reconciliation, variance reason, duplicate/locked closeouts) and API docs are included.
- Still required: run CI, resolve failures, then implement the Manager Finance UI and browser flow. A controlled audited reopen/late-activity workflow and multiple till allocation remain future requirements; do not use this first increment as production-grade statutory accounting.


## Daily sales and Manager closeout — backend merged 2026-12-29
- Backend PR #21 merged as `3263ee958939513309825b18335ffdd9bade0aec`; latest backend CI run #125 passed.
- Manager-only daily summary uses completed-order timestamps and explicit IANA business time zone with DST-aware local-day boundaries.
- Separates gross completed sales, cash/card/other recorded tenders, and unpaid balances. It does not infer refunds, discounts, tax, tips, expenses, inventory, labor, COGS or profit.
- One café-wide cash session per business date/time zone records opening float, expected cash, counted cash, external card batch total, cash/card variances and variance reason. Closed snapshots are locked; subsequent same-day sales trigger an activity warning.
- SQLite V5 and PostgreSQL V12 migrations and integration tests are merged. Multiple tills and audited reopen/adjustment remain future work.


## Finance frontend merged
- Frontend PR #44 merged as `85b693b0f7262ec8e356b459536b4a6d44d15d47`; Frontend CI run #125 passed.
- Manager Finance workspace is live in frontend main; browser verification against the local SQLite API remains outstanding.
- Backend PR #22 merged as `1d727bd7a97a3448c30ccd9a993036f2bd0e252d`; Backend CI run #128 passed. Unknown opening float/expected cash are now null until the cash session is opened.



## Finance overview and BI reporting API — merged 2026-12-29
- Backend PR #23 merged as `f0eb63a9a75753e47e8a52d8d150ffc56995b0a9`; Backend CI run #133 passed.
- Added Manager-only read-only `GET /api/v1/staff/finance/overview?fromDate=&toDate=&timeZone=`.
- Returns inclusive local business-date aggregates, daily series including zero-order days, and completed-order source rows with business date, completion timestamp, order type, total, payment status/method, collected amount and unpaid balance.
- Sales are attributed by completed-order timestamp in the supplied IANA time zone. Cancelled and unfinished orders are excluded.
- Reports are capped at 366 days and 5,000 completed orders; oversized reports are rejected rather than silently truncated.
- Integration coverage verifies aggregate/tender calculations, daily series, source drill-down, cancelled-order exclusion, Manager-only access and invalid ranges.
- No unsupported refunds, discounts, tax, tips, expenses, inventory, COGS, labor, margin or profit are inferred.


## Sales and menu analytics — implementation in progress
- Backend branch: `feature/sales-menu-analytics`.
- Adds immutable category ID/name snapshots to order lines at order placement. Existing historical lines remain unattributed rather than being assigned their current menu category.
- Adds Manager-only `GET /api/v1/staff/finance/sales-analysis` for completed gross sales by menu item, historical category and order channel, plus units sold and completed order counts.
- Uses order-line quantity × captured unit-price for item/category gross; channel gross uses completed order total. Cancelled and unfinished orders are excluded.
- Uses inclusive IANA local business dates; capped at 366 days and 5,000 completed orders.
- Integration tests cover item/category/channel aggregates, legacy unattributed lines, Manager-only access and invalid dates/time zones.
- Discounts/refunds/tax/tips/costs/profit are deliberately excluded until source records and workflows exist.


## Sales and menu analytics — implementation in progress
- Branch: `feature/sales-menu-analytics`.
- SQLite V6 and PostgreSQL V13 migrations add nullable category ID/name snapshots to order lines. New orders capture category identity/name at placement; legacy rows remain null.
- Adds Manager-only `GET /api/v1/staff/finance/sales-analysis?fromDate=&toDate=&timeZone=`.
- Returns completed gross sales, order count, units sold, category sales, item sales and order-channel totals. Item/category revenue uses quantity × captured unit price; channel revenue uses completed order total.
- Historical rows without category snapshots are grouped as unattributed legacy sales; no current menu category is backfilled into history.
- Integration tests cover aggregates, historical unattributed lines, Manager-only access and invalid date/time-zone inputs.
- Discounts, refunds, tax, tips, COGS, margin and profit are excluded until source data exists.
- CI verification pending.


## Sales and menu analytics — merged 2026-12-29
- Backend PR #24 merged to `main` as `6d541e3e052f895ae385ee2ac28949517f17403a`.
- PR CI run #141 (`52521013149`) passed on the exact merged source head `3dbf9cee741bc7419557cca09306d3615a57ba59`; the Maven test-and-package job succeeded.
- Historical order-line category snapshots and Manager-only sales/menu analytics are now on main. Existing legacy lines remain explicitly unattributed.
- Discounts, refunds, tax, tips, item costs, COGS, margin and profit remain excluded until those source records exist.
- The post-merge `main` push workflow is a separate verification and was still running at the time of this update.


## SQLite closeout version-column correction — in review
- The closeout entity uses @Version Long, while the original SQLite V5 migration declared version INTEGER; SQLite JDBC exposes these as different JDBC types and Hibernate schema validation rejects startup.
- Branch fix/sqlite-closeout-version-type adds SQLite V7, rebuilding the closeout table with version BIGINT while copying every existing row and version value. The PostgreSQL schema and entity type remain unchanged.
- Validation and CI are pending. Do not delete the local SQLite database; the forward migration is designed to preserve closeout data.


## Supplier and expense bookkeeping — merged 2026-12-29
- Backend PR #26 merged to `main` as `f12319f43c58883b199996f4385302aed0def572`; backend CI passed on the merged commit.
- Manager-only endpoints support supplier listing/creation, expense bill listing/creation, and append-only bill payment entries:
  - `GET/POST /api/v1/staff/finance/suppliers`
  - `GET/POST /api/v1/staff/finance/expenses`
  - `POST /api/v1/staff/finance/expenses/{id}/payments`
- Bills capture supplier, invoice number, description/category, incurred/due dates, ISO currency, net/tax/gross amounts, recurring classification, creator and status.
- Payment entries capture amount, timestamp, method, reference, note and actor. Partial payments update paid/outstanding totals; overpayment is rejected. Optimistic locking prevents concurrent payment allocation from silently overwriting bill state.
- SQLite V8 and PostgreSQL V14 are forward-only migrations. Existing café data is preserved.
- Frontend Manager Finance integration is in ai-cafe PR #47; not yet merged at the time of this status update.
- Recurring is descriptive only. No receipt attachment, supplier credits, PO matching, AP aging, general-ledger posting or profit/COGS reporting is implemented. No gateway or bank integration.


## Inventory & recipe costing — first increment in review
- Branch: `feature/inventory-master-data`.
- Adds Manager-only ingredient master data with a defined base unit (G, KG, ML, L, EACH), notes, active/inactive state and case-insensitive duplicate protection.
- Adds Manager-only stock-location master data with descriptions, active/inactive state and case-insensitive duplicate protection.
- Uses forward-only SQLite V9 and PostgreSQL V15 migrations. No existing records are deleted or rewritten.
- Inactive ingredients and locations remain in the database; no hard-delete API is exposed.
- This is master-data setup only. It does not claim stock quantities, purchase costs, inventory valuation, recipe costs or COGS. Stock receipts/movements, unit conversions, supplier purchase pricing and recipe BOM are later increments.
- Integration tests cover Manager-only access, creation, duplicate prevention, unsupported units and deactivation.
- Frontend integration and CI are pending.


## Inventory purchase units and supplier price history — implementation in review
- Branch: `feature/inventory-purchase-prices`.
- Adds supplier-specific purchase pack definitions linked to existing ingredients and suppliers. Pack quantity/unit are converted to the ingredient's canonical base unit (G/KG, ML/L, or EACH); cross-dimension conversions are rejected.
- Adds append-only supplier price history per purchase pack, retaining ISO currency, price per pack, effective date, invoice reference, notes, actor and recording timestamp. Historical prices are not overwritten.
- Adds Manager-only APIs under `/api/v1/staff/inventory/purchase-packs` and `/purchase-packs/{id}/prices`.
- SQLite V10 and PostgreSQL V16 are forward-only migrations; no existing data is reset.
- Integration tests cover 10 kg to 10,000 g conversion, price history retention/order, dimension mismatch and Manager-only access.
- This increment records purchase pack conversions and prices only; it does not receive stock, change on-hand quantities, value inventory, or calculate COGS/profit.
- CI pending. No production deployment.


## Current handoff — inventory stock movements (2026-12-30)

- Inventory master data is merged in backend PR #28 (SQLite V9/PostgreSQL V15); supplier purchase packs and append-only price history are merged in backend PR #30 (SQLite V10/PostgreSQL V16). Earlier status entries describing these as pending are historical.
- Current branch: `feature/inventory-stock-movements`.
- This increment adds an append-only `inventory_stock_movements` ledger. Signed quantities are stored in the ingredient's canonical base unit; on-hand balances are derived by summing movements per ingredient and location.
- Supported operations: receive stock from an existing supplier purchase pack; record waste; transfer stock between two locations (paired out/in rows); and record a physical count with the resulting signed adjustment and the actual counted quantity.
- Each operation requires a client-generated request UUID. The server stores a request fingerprint and returns the original movement(s) on a matching retry, preventing duplicate stock receipt on network retries. Reusing the request ID with a different payload is rejected.
- Stock cannot be reduced below zero by waste or transfer. Ingredient-level database writes serialize stock checks and movement appends. Transfers are transactional.
- Each movement stores actor, timestamp, reason/reference where applicable, source purchase pack for receipts, and immutable movement details. There are no update/delete endpoints.
- Manager-only endpoints: `GET /api/v1/staff/inventory/balances`, `GET /api/v1/staff/inventory/movements`, `POST /api/v1/staff/inventory/receipts`, `POST /api/v1/staff/inventory/waste`, `POST /api/v1/staff/inventory/transfers`, and `POST /api/v1/staff/inventory/counts`.
- SQLite V11 and PostgreSQL V17 are forward-only migrations; existing inventory master, purchase-price and café records are retained.
- This is quantity tracking only. Purchase prices are not automatically allocated to receipts; no inventory valuation, FIFO/weighted-average costing, recipe costing, COGS, margin or profit is calculated.
- Integration tests cover receiving and idempotent retry, waste, transfer, count variance, insufficient-stock rejection, balance aggregation and Manager-only authorization. CI and review are pending.
- No production deployment or server changes.


## Inventory stock movement ledger — merged 2026-12-30

- Backend PR #31 merged to `main` as `e33ebad444b2fdb7be5cbd5adf8ae482d912bf52`; backend CI run #158 (`52700846736`) passed on the exact PR head.
- SQLite V11 and PostgreSQL V17 add an append-only movement ledger without deleting or rewriting existing inventory, purchase-price or café records.
- Manager-only APIs support balance reads, movement history, supplier-pack receipts, waste, paired inter-location transfers and physical stock counts.
- On-hand quantity is the signed sum of movement quantities per ingredient/location, expressed in the ingredient's canonical base unit.
- Request UUID plus payload fingerprint makes a matching retry return the original movement(s); reusing a request UUID for a different payload is rejected. Ingredient-level database writes serialize stock checks. Waste and transfers cannot make a location balance negative.
- Movements retain actor, timestamp, reason/reference and source purchase pack where applicable. No update/delete endpoints are exposed.
- This increment tracks quantity only. Purchase prices are not allocated to receipts; inventory valuation, costing methods, recipes, COGS, margin and profit remain unimplemented.
- No production server or deployment configuration was changed.


## Recipe and bill-of-materials foundation — merged 2026-12-30

- Backend PR #33 merged to `main` as `2d46dcf098bb80c9d59cfe3d563b86ddc93a4187`; PR CI run #162 passed on exact head `a215678e4667337478064eac505cb1644b6a0fd7`.
- Adds append-only versioned recipes linked to existing menu items. Each revision records positive batch yield in saleable portions (EACH), notes, creator and timestamp.
- Recipe lines link active ingredients and store positive quantities in each ingredient's canonical base unit (G, KG, ML, L or EACH). Duplicate ingredient lines in one revision are rejected.
- New revisions preserve earlier recipe headers and ingredient lines. Menu-item row locking and a unique (menu_item_id, version) constraint serialize revision numbering.
- Manager-only APIs: `GET /api/v1/staff/inventory/recipes`, `GET /api/v1/staff/inventory/recipes/menu-items/{menuItemId}`, and `POST /api/v1/staff/inventory/recipes`.
- SQLite V12 and PostgreSQL V18 are forward-only migrations. Recipe records reference existing menu items and ingredients; existing stock and purchase records are not rewritten.
- Recipe definitions only: no stock deduction, theoretical usage, purchase-price allocation, recipe cost/COGS/margin/profit, or automatic production batches.
- No production deployment or server changes.


## Theoretical ingredient usage and stock variance — merged 2026-12-30

- Backend PR #35 merged as `6b4c039de8037719aa0af7ca5f7b566892e24f0b`; PR CI run #167 passed.
- New order lines snapshot the recipe revision at placement. Older orders without a recipe remain unmapped.
- Manager-only usage analysis reports theoretical ingredient quantities from completed orders and recipe snapshots, plus waste and signed stock-count adjustments by location.
- SQLite V13/PostgreSQL V19 add a nullable recipe snapshot reference. Existing order rows remain preserved.
- Analysis only; no automatic stock deduction, valuation, recipe costing, COGS, margin or profit.

## Receipt-to-supplier-price linkage — merged 2026-12-30

- Backend PR #37 merged to `main` as `40beec65c30bc5cd6a074b890c1a3ea1e9803c18`; backend PR CI run #174 passed on exact merge-test head `e083eeb406d6ff51bcf797099960fe66bb2d09ea`.
- Stock receipt requests may reference an existing append-only supplier price-history record. The backend verifies that the price belongs to the exact purchase pack and is not future-effective.
- Receipt movement rows preserve the selected price-record ID; movement responses expose currency, per-pack price, effective date and invoice reference for audit/drill-down.
- Price linkage is optional so deliveries can still be received when invoice pricing has not yet been entered. Existing receipts remain unpriced and are not backfilled.
- Request fingerprints include the selected price record; the null-price fingerprint remains compatible with receipts created before this change.
- SQLite V14 and PostgreSQL V20 add a nullable price-source foreign key. Existing stock and purchase records are retained.
- This is cost-source traceability only. It does not allocate purchase cost to stock, calculate inventory valuation, choose FIFO/weighted-average costing, or calculate recipe cost/COGS/margin/profit.
- No production deployment or server changes.


## Inventory receipt price coverage — merged 2026-12-30

- Backend PR #40 merged to `main` as `8594bb993ba2b85614a0e23f834538660f2ed9fe`; backend CI run #186 passed on exact PR head `124319175835de5bdd7ab472d63f357a5cceb27c`.
- Manager-only read-only endpoint: `GET /api/v1/staff/inventory/cost-coverage?fromDate=&toDate=&timeZone=`.
- Reports priced and unpriced receipt counts and quantities by ingredient and stock location. Overall coverage percentage is based on receipt count; quantity coverage is calculated only within each ingredient/location's canonical unit, never across incompatible units.
- Priced receipt observations are separated by ISO currency. The quantity-weighted observed purchase price per canonical base unit uses linked receipts only; currencies are never combined or converted.
- Inclusive IANA business-date range; maximum 366 days and 10,000 receipts. Oversized reports are rejected rather than truncated.
- Historical receipts without price links remain explicitly unpriced. No price is inferred or backfilled.
- This is a costing-readiness and purchase-price analysis only. It does not value current on-hand stock or calculate inventory valuation, FIFO/weighted-average inventory cost, recipe cost, COGS, margin or profit.
- Integration tests cover mixed priced/unpriced receipts, separate currencies, quantity coverage, unit-price calculations and Manager-only access. No production deployment or server changes.


## Moving weighted average costing policy — documented 2026-12-30
- Approved policy document: `docs/INVENTORY_MOVING_WEIGHTED_AVERAGE.md`, merged in backend PR #43 (commit `708650fb4e1daed0fa6812337c05735c2cb43e6c`). Frontend policy/roadmap update is merged in frontend PR #65 (commit `efecdb8ebb20f708b3b0f2ffbd3f2a6f2f01f7f8`).
- Costing method is moving weighted average, separately for each ingredient at each stock location. Initial valuation base currency is EUR and is intended to be configurable through a future controlled, audited revaluation workflow.
- The document defines receipt FX capture, opening stock valuation, unpriced stock treatment, waste/issues, transfer value conservation, stock-count gains/losses, currency changes, audit/idempotency and decimal-safe calculation requirements.
- **No valuation engine, costing schema, API, or UI has been implemented yet.** Existing inventory quantities and supplier price history remain separate from inventory valuation. Existing stock is not assigned guessed costs.
- Next implementation increments: valuation schema/settings and opening valuation; then priced receipt FX and moving-average calculation; then issues/transfers/counts; then Manager UI and controlled currency revaluation. No production migration/deployment.


## Moving weighted-average supplier receipt valuation — merged 2026-12-30

- Branch: `feature/inventory-receipt-weighted-average`.
- Priced supplier receipts now calculate source invoice amount from the exact linked purchase-price record and pack count, then apply the moving weighted-average formula per ingredient and location.
- Base-currency receipts record an explicit 1:1 rate. Foreign-currency receipts are valued only when a Manager supplies a positive exchange rate, rate date, and source note; no rate is fetched or inferred.
- Valuation events preserve source currency/amount, exchange rate/date/source, converted base amount, actor, timestamp, and resulting quantity/value. The original supplier price record remains unchanged.
- Unpriced receipts and foreign-currency receipts without a rate still update physical stock only; they remain UNVALUED or become OUT_OF_SYNC rather than receiving an invented cost. A later priced receipt does not silently value earlier unpriced stock.
- SQLite V16 and PostgreSQL V22 extend the append-only valuation event ledger. The existing V15/V21 valuation foundation is retained.
- Integration tests cover EUR receipt valuation, successive-receipt weighted-average blending, manual USD-to-EUR conversion, unpriced stock remaining unvalued, idempotent stock receipt retries, and existing inventory workflows.
- Waste, transfer and physical-count valuation were added in backend PR #48. Manager Inventory valuation UI is merged in frontend PR #67. No COGS, margin, profit, automatic FX lookup or currency-change workflow is included.
- No production migration or deployment.


## Moving weighted-average stock movement valuation — merged 2026-12-30

- Supplier receipt valuation is merged in PR #47. This increment applies moving-average valuation to waste, transfers and physical count adjustments, subject to the approved no-invented-cost rule for count gains.
- Waste reduces stock value at the location's current average cost; disposing of the full remaining quantity removes the full remaining value to avoid rounding residue.
- Transfers remove value from the source at its current average and add that same value to the destination, preserving value across locations when both sides have reliable synchronized valuations. If either side is unvalued or out of sync, neither valuation side is silently guessed; stock movement is recorded and affected balances visibly become/out remain out of sync or unvalued.
- Physical count decreases remove the valued quantity at the current location average; a count to zero removes the remaining known value. A positive count gain is not assigned the existing average: the known valuation snapshot remains unchanged and the balance is exposed as OUT_OF_SYNC until a later verified count brings physical quantity back to the known-valued quantity or below.
- SQLite V17 and PostgreSQL V23 expand the append-only valuation event types. Paired transfer events use deterministic leg request IDs while the stock transfer remains one atomic operation.
- Backend PR #48 merged as `cd2cf4cc08104c5eace8e1d3d97b552793d133e1`; exact-head CI run #52719362816 passed. Tests verify waste, value-conserving transfers, count losses, unvalued count gains and later count reconciliation against a priced EUR stock receipt.
- Frontend Manager valuation UI merged in PR #67 with CI run #52720679217 passing. No COGS, margin, profit, automatic FX lookup, currency-change workflow, production migration or deployment.


## Count-gain valuation policy correction — merged 2026-12-30
- The approved costing policy requires positive physical-count gains without purchase-cost evidence to remain unvalued. The previous movement implementation applied the existing average to found stock, contrary to that policy.
- Backend PR #49 merged as `1bd8a5185d7d4a7bb2f85e7ab10c0c8535be92e`; exact-head CI passed. A count gain leaves the known valuation snapshot unchanged and makes the balance OUT_OF_SYNC, hiding value and average unit cost. A later count at or below the known-valued quantity can reconcile the valued portion; count-to-zero clears the remaining known value.
- Integration tests cover the unvalued gain, subsequent verified count reduction, and count-to-zero. No cost is invented and no schema migration is required.
- No schema migration was required. No production migration or deployment.


## Controlled base-currency change — merged (2026-12-30)
- Backend PR #50 merged as `a9433238ae4bcc46a62f0509d8f540a3ee038bef`; exact-head CI run #52723331133 passed. The merged implementation adds Manager-only POST `/api/v1/staff/inventory/valuation/base-currency` and GET `/currency-changes`.
- A change requires the expected current currency, target ISO currency, positive manually supplied rate (units of new base currency per one unit of old base currency), rate date, rate source note and reason. No automatic FX lookup is used.
- All currently held stock must have a synchronized, evidence-backed valuation before conversion. Any unvalued or out-of-sync positive stock blocks the change; no partial conversion or guessed value is allowed.
- Conversion revalues each ingredient/location snapshot atomically, appends a source-to-new-base valuation event, records a global currency-change audit event, and advances the settings effective timestamp. Historical receipt events and source-currency invoice records are not rewritten.
- The settings singleton is locked before ingredient locks; all stock-writing flows acquire the same settings lock before ingredient locks to serialize currency changes against receipts, waste, transfers, counts and opening valuations.
- SQLite V18 and PostgreSQL V24 add the forward-only audit schema and event type. Post-merge CI run #52723845063 is still running. No production migration or deployment.


## Evidence-backed valuation for additional counted stock — merged (2026-12-30)
- Backend PR #56 merged as `abbd11ce37a971da9b214062279b372836d31be5`; exact-head CI run #52726282142 passed. The merged implementation adds Manager-only POST `/api/v1/staff/inventory/valuation/evidence-adjustment`.
- The Manager confirms the exact live on-hand quantity and supplies source currency, source amount, reason and optional reference. Foreign-currency evidence additionally requires a manually supplied positive rate, rate date and source note; same-base-currency evidence uses an exact 1:1 identity rate.
- The endpoint values only the positive quantity difference between the known valued snapshot and current physical stock. It adds that evidence-backed amount to the existing inventory value and brings the valuation quantity into sync; it never re-prices the previously valued quantity.
- The event preserves source currency/amount, rate/date/source, base amount, quantity/value delta, resulting balance, actor and timestamp. Exact retries are idempotent. Stale confirmed quantities, missing prior valuation, non-positive differences and unsupported costs are rejected.
- Valuation balance responses expose known valued quantity and additional unvalued quantity while keeping monetary value and average unit cost hidden until synchronized.
- SQLite V19 and PostgreSQL V25 add the append-only `COUNT_GAIN_VALUATION` event type. Post-merge CI run #52726582450 is still running. No production migration or deployment.


## Location-based theoretical recipe cost estimates — merged (2026-12-30)
- Backend PR #59 merged as `204b704f981a1a62067d43bc343c9a40f696851a`; exact-head CI run #52728315841 passed. The merged implementation adds Manager-only GET `/api/v1/staff/inventory/valuation/recipe-costs?locationId=`.
- For each menu item, the endpoint uses the latest append-only recipe version and calculates ingredient line cost using the selected location's current moving-weighted-average unit cost.
- Batch cost and cost per menu unit are returned only when every recipe ingredient has a synchronized, valued balance in the current base currency. Otherwise the result is `INCOMPLETE_COST`, exposes line-level missing valuation status and coverage, and returns no total cost.
- Menu items without a recipe are `NO_RECIPE`. Estimates are location-specific and reflect current stock valuation, not historical order recipe snapshots.
- This is a current theoretical recipe-cost estimate only. It does not deduct stock, allocate costs to completed sales, calculate COGS, margin or profit. No production migration or deployment.


## Recipe ingredient source-location mapping — merged (2026-12-30)
- Backend PR #61 merged as `e37469f82f3babff0405da7b8d3150d4f7cfdf35`; exact-head CI run #52729656150 and post-merge CI run #52729919691 passed. The merged implementation adds an optional stock location to each immutable recipe ingredient line. New Manager-created recipes can assign a source location per ingredient; old recipe versions remain explicitly unassigned and unchanged.
- Recipe history responses expose the saved source location. The location-based theoretical cost endpoint now uses each line's assigned location; its selected location is only a fallback for legacy unassigned lines.
- Adds SQLite V20 and PostgreSQL V26 migrations, Manager recipe API validation for active locations, and integration coverage for recipes sourcing different ingredients from different locations.
- This is preparation for auditable sales stock issues and COGS; no stock is deducted on order completion yet. No production deployment. SQLite V20 and PostgreSQL V26 migrations will run automatically on next backend startup; no production database migration has been performed.


## Completed-order stock consumption and actual ingredient COGS — merged (2026-12-30)
- Backend PR #63 merged as `bc1d99bcd6b94e65b73ee9153f10794bf923afd7`; its exact-head CI passed. It adds all-or-nothing sale issues inside the existing order-completion transaction.
- It uses each order line's immutable recipe snapshot and each recipe ingredient's assigned source location. Ingredient requirements are normalized to the ingredient base unit and aggregated by ingredient/location.
- Before any stock write, the service locks the costing settings and ingredient rows in stable order, then verifies every required ingredient/location is active, has sufficient physical stock, and has a synchronized `VALUED` moving-average balance in the current base currency.
- If any item lacks a recipe/location, stock is insufficient, or valuation is missing/out of sync, the order still completes but its costing state is `PENDING`; no sale issue is posted for any ingredient. Only recoverable stock/valuation blockers are marked retryable.
- If every line passes, stock movements and valuation events are posted as `SALE_ISSUE` and the order stores the actual COGS total and currency. Order row locking and deterministic issue IDs protect against duplicate completion submissions.
- Existing completed orders migrate as `NOT_ASSESSED`; no historic stock is deducted or historic COGS invented.
- Managers can retry only recoverable pending costing after correcting stock or valuation; the order row lock and deterministic operation IDs prevent duplicate postings. Missing recipe/location snapshots are not retryable because completed orders retain their original recipe snapshot.
- SQLite V21 and PostgreSQL V27 migrations; integration tests cover successful consumption, all-or-nothing pending behavior, Manager-only retry, and duplicate-safe posting. No production migration/deployment; post-merge CI for the later Finance report is tracked separately.


## Actual ingredient COGS Finance reporting — merged (2026-12-30)
- Backend PR #65 merged as `8259230645a23707ee691cf543a72cd06a04c7d9`; it extends the Manager-only Finance overview with actual recipe-based ingredient COGS grouped by business date and currency.
- The report includes posted COGS order count, pending count, historical/not-assessed count, currency totals, daily currency totals and per-order costing status/reason.
- COGS amounts remain grouped in the currency recorded at completion; no historical currency conversion or invented FX is applied.
- Only completed orders with `POSTED` costing contribute to COGS totals. Pending and NOT_ASSESSED orders are visible in coverage counts but excluded.
- Integration tests verify currency separation and Manager-only access. Post-merge Backend CI is running; no production deployment.


## Optional inventory module — sales remain independent (2026-12-30)
- Backend completion flow now distinguishes a café that does not track ingredients from an order with incomplete recipe coverage.
- If none of the sold order lines has a recipe snapshot, the order completes normally, no stock movement is attempted, and costing is marked `NOT_ASSESSED` with an explicit “inventory tracking is not configured” explanation. It is not mislabeled as a recoverable `PENDING` costing failure.
- If at least one sold item has a recipe but another sold item has no recipe snapshot, the all-or-nothing stock issue remains unposted and costing is `PENDING` with a clear unmapped-item explanation. Existing stock/valuation blockers retain their retry rules.
- Added order-workflow integration assertions proving that an unpaid order completes, remains visible in Finance gross sales/unpaid balances, and is counted as not assessed when inventory is not configured. Backend PR #66 merged to `main` as `6f85f2a28a0391c224c443c353451034302c32ab`; exact-head CI run #52744501502 passed. No database migration was required; the existing `NOT_ASSESSED` status and note columns are reused.


## Sales currency dependency for contribution reporting — identified (2026-12-30)
- The current order and Finance overview records do not persist a transaction currency on each sale; the existing EUR base-currency setting belongs to inventory valuation. The Finance API therefore reports sales totals without a currency field while ingredient COGS is grouped by its recorded valuation currency.
- Do not subtract these amounts or draw a combined sales-versus-ingredient-contribution chart until a shared café financial currency is defined, captured immutably for sales, and reconciled with inventory valuation currency changes. No FX may be inferred.
- Current completed-order totals are not yet a full net-sales basis: discounts/refunds and tax/tip treatment are not yet implemented as transaction-level adjustments. Contribution reporting must wait for those definitions and records as well as compatible currency and complete COGS coverage.
- The product requirement remains: once currency and cost coverage are compatible and complete, show ingredient contribution (net sales less actual ingredient COGS), not net profit. Until then, keep sales and COGS separate and label the missing dependency clearly.


## Inventory-only manual receipt workflow — implementation in progress (2026-12-30)

- Added Manager/staff API support for recording a manual stock receipt by ingredient, location and base-unit quantity, without creating or linking a supplier, purchase pack or purchase order.
- Optional total receipt value is entered in the current inventory valuation base currency and feeds the same moving weighted-average valuation event stream. If cost is unknown, the physical stock movement is retained but no value is invented; the valuation is visibly UNVALUED or OUT_OF_SYNC as appropriate.
- Added integration coverage for supplier-free manual receipts, weighted-average blending across two priced receipts, idempotent retries, and unpriced stock remaining unvalued.
- No database migration is required; the existing stock movement and valuation ledgers are reused. Existing supplier-linked receipt APIs remain available for the future optional Purchasing workflow.
- Frontend supplier-independent manual receipt UI and removal of supplier/purchase-pack dependencies from Inventory loading merged in frontend PR #82; CI passed. Backend PR #67 and frontend PR #82 are merged. Local Windows SQLite end-to-end testing remains the final user-side verification.


## Partial recipe costing and stock-shortage handling — implementation in progress

- Recipe-based stock issue is now item/ingredient scoped: menu items with valid recipe snapshots are processed even when another sold item has no recipe.
- When required quantity exceeds available stock, the ledger issues only the quantity physically available, reducing that location's balance to zero without allowing negative stock. The shortage is recorded in the order costing note and is neither deducted nor costed.
- Available unvalued or out-of-sync stock is still physically issued so the stock ledger reflects what the café used; its unknown value is not invented or included in COGS. The affected valuation remains visibly out of sync/unvalued for reconciliation.
- Orders are marked `POSTED` only when every sold item is recipe-covered and every required ingredient quantity is fully available and valued. Otherwise they are `PARTIALLY_COSTED`, with valued physical issues and any supported estimated shortage COGS clearly explained. Orders with no recipe tracking remain `NOT_ASSESSED`.
- Finance overview separates fully posted, partially costed, pending and not-assessed counts. Currency totals include recorded COGS from both fully and partially costed orders, with estimated shortage cost included only when supported by a reliable positive pre-issue average.
- Backend PR #68 merged to `main` as `9db42ceef0fd64b596e2777f35eb65434b30aa0b`; exact-head Backend CI run #52764259054 passed Maven integration tests and packaging.
- Integration tests cover mixed recipe/no-recipe orders, insufficient stock with zero-ending balances, and physical issues where valuation is unknown. Local Windows SQLite verification remains pending.


## Estimated COGS for unrecorded ingredient shortages
- When recipe demand exceeds positive, synchronized, valued on-hand stock, issue only the available physical quantity so stock never becomes negative.
- Include the missing quantity's estimated cost in the order's partial COGS using the pre-issue moving weighted-average unit cost. The order note explicitly identifies the estimate and its basis.
- Do not create inventory quantity, stock receipt, or inventory-asset valuation for the shortage. If no positive synchronized valued balance provides a reliable average cost, leave the shortage unvalued.
- Backend PR #69 merged to `main` as `e9efb6315b1c184a565923fead5f643f73bc0899`; exact-head CI run #52918302904 passed. Positive synchronized valued stock is physically issued only up to available quantity; the missing quantity is estimated at the pre-issue moving average for order COGS, without a fake stock movement or inventory-asset adjustment. If no reliable positive valued balance exists, the shortage remains unvalued.


## Inventory implementation handoff — 2026-12-31

The planned Inventory coding scope is implemented and merged; only local Windows SQLite end-to-end verification remains before sign-off.

- Supplier-independent manual stock receipts: backend PR #67 and frontend PR #82; CI passed.
- Inventory valuation panel and navigation/UX refinements: frontend PRs #83 and #85; CI passed.
- Recipe ingredient entry supports grams/millilitres and converts to canonical stock base units; frontend PR #85; CI passed.
- Per-menu-item partial recipe costing and explicit shortage handling: backend PR #68 and frontend PR #86; CI passed.
- Estimated shortage COGS using the pre-issue moving average, with no fabricated stock movement or inventory-asset change: backend PR #69; exact-head CI passed and merged.
- Transfers, waste, physical counts/adjustments, moving weighted-average valuation, evidence-backed count-gain valuation, recipe/location cost estimates, order-level COGS, and Finance COGS reporting are already implemented.
- Keep contribution/profit reporting out of Inventory sign-off until sales currency and discounts/refunds/tax/tips semantics are implemented consistently.
- Local test sequence: shortage estimate; location transfer; waste; stock count/adjustment; unpriced manual receipt and evidence-backed valuation; end-to-end Inventory-only workflow. After optional Purchasing is built, test both integrated Inventory+Purchasing and Purchasing independently.


## Purchasing — first backend increment in progress
- Branch: feature/purchasing-purchase-orders.
- Reuses the existing Finance supplier directory; no duplicate supplier entity or supplier records.
- Adds Manager-only purchase order draft creation, retrieval/listing, draft editing, submission and reasoned cancellation.
- Purchase order lines are free-description snapshots (description, quantity, unit, unit price and line total), so Purchasing can operate without Inventory.
- Adds forward-only PostgreSQL V28 and SQLite V22 migrations and integration tests for permissions, totals, draft lifecycle, immutability after submission, inactive suppliers and date validation.
- Delivery receiving, partial receiving, supplier invoice matching and Inventory stock-ledger integration are deliberately deferred to subsequent increments.
- CI and review are pending; do not merge until required checks pass.


## Purchasing delivery receiving — implementation in progress
- Backend branch: `feature/purchasing-delivery-receiving`.
- Adds immutable receipt headers and line snapshots, with separate SQLite V23 and PostgreSQL V29 migrations.
- Adds Manager-only partial/final receiving endpoints and receiving history.
- Order-line responses expose cumulative received and outstanding quantities; order receiving status is derived from receipt totals.
- Prevents over-receiving and uses an order-level lock for concurrent receipt protection.
- Request keys are idempotent; same-key/different-payload retries are rejected.
- This increment intentionally does not write Inventory stock movements or valuation. Purchasing remains usable without Inventory.
- Integration tests cover partial then final delivery, outstanding quantities, history, over-receipt rejection, authorization and idempotent retry behavior.
- CI/review pending. Do not merge until required checks pass.


## Purchasing-to-Inventory receipt posting — implementation in progress
- Backend branch: `feature/purchasing-post-receipts-to-inventory` (PR #74).
- Mapped delivery receipt lines now post physical quantities to the selected Inventory location after the immutable Purchasing receipt has committed.
- Received order-line quantities are converted to ingredient base units using the linked supplier purchase-pack conversion.
- Actual delivered-line unit cost and received quantity provide source-cost evidence; planned PO prices are not treated as actual cost. Same-currency receipts use identity conversion, while foreign-currency valuation requires a documented rate, date and source. If actual cost is missing, physical stock is still posted and valuation remains unvalued until safe retry.
- Missing/invalid FX evidence or an out-of-sync valuation does not block physical stock posting; the receipt line remains visibly `POSTED_UNVALUED` with an explanation and can be retried with evidence when safe.
- Each receipt line has a deterministic stock operation ID, posted quantity, valuation status, base currency/value and audit note. Delivery receipt commit is isolated from Inventory posting failures.
- Delayed valuation is blocked after subsequent stock movements to avoid retroactively overstating remaining stock; use the existing confirmed-on-hand cost-evidence workflow for later reconciliation.
- Added SQLite V25 and PostgreSQL V31 migrations, with integration tests for exact-once posting, moving weighted-average value, foreign-currency unvalued stock, FX retry and delayed-retry safety.
- Backend CI run #52947077642 passed Maven integration tests and packaging. Awaiting exact-head verification after documentation updates and frontend PR #99.


## Supplier invoices — implementation in progress
- Backend PR #75 adds Manager-only supplier invoice draft creation/editing, recording and draft voiding.
- Invoice currency is inherited from its submitted purchase order; no foreign exchange is inferred.
- Invoice subtotal and total are calculated server-side from entered invoice line prices and explicit tax amount.
- Three-way matching compares cumulative invoice quantities with ordered and received quantities and checks invoice unit prices against PO prices.
- Match outcomes: `MATCHED`, `PENDING_RECEIPT`, and `DISCREPANCY`, with line-level explanations and recorded receipt/invoice quantity snapshots.
- Pending-receipt matches refresh dynamically when later deliveries arrive.
- Recorded invoices cannot be edited or voided; duplicate supplier invoice numbers are rejected case-insensitively.
- SQLite V26 and PostgreSQL V32 migrations and integration tests added. Backend CI run #52948931976 passed.
- Supplier credit notes are now implemented and merged in backend PR #76 and frontend PR #101.
- Remaining Purchasing finance work: supplier payment allocation and accounts-payable aging.


## Supplier payments and accounts payable — implemented; local verification pending
- Add immutable supplier payment records with one payment allocated across one or more invoices for the same supplier and currency.
- Allow partial settlement while preventing allocations above the invoice's remaining balance after recorded credits and prior payments.
- Serialize credit-note and payment balance changes through the purchase-order write lock; no payment gateway is connected.
- Require stable idempotency keys and payload fingerprints so network retries cannot create duplicate supplier payments.
- Add an accounts-payable aging report grouped by currency, with current, 1–30, 31–60, 61–90, over-90, no-due-date and supplier-credit buckets.
- Do not infer due dates, FX rates or cross-currency totals. Payments inherit the selected invoice currency.
- Backend PR #77 passed exact-head CI and merged. Local Windows SQLite verification remains required.


## Supplier purchase history and performance — implementation in progress
- Add searchable purchase history across orders, delivery receipts, supplier invoices, credits and allocated payments.
- Add supplier-level delivery reliability, on-time rate, average lead time, invoice match/discrepancy counts and spend summaries by currency.
- Keep supplier metrics scoped to the selected date range; no currency conversion or combined cross-currency totals.
- Backend CI and merge are pending; local Windows SQLite verification remains required.


## Purchasing-to-Inventory actual receipt-cost correction — in review (2026-12-31)
- The earlier implementation used the Purchase Order's planned unit price as Inventory cost. This is superseded: a planned price is not proof of the amount actually charged by the supplier.
- Delivery receipt lines now accept and persist an optional actual supplier unit price in the Purchase Order currency. If it is absent, physical stock is still posted once, while valuation remains unvalued.
- A Manager can supply the missing actual unit price during safe retry. Foreign-currency valuation still additionally requires a documented exchange rate, date and source. Retries reuse the deterministic stock movement operation and never add the physical quantity twice.
- A previously recorded actual receipt unit price cannot be silently changed during retry; corrections to an already recorded cost must use a separate valuation-adjustment workflow.
- Added PostgreSQL V35 and SQLite V29 migrations, API/UI support, and integration coverage for actual cost differing from the PO price and for valuation-only retry after missing cost.
- Inventory posting failure recovery under an unavailable Inventory service and local Windows SQLite verification remain explicit completion gates. CI is pending; do not merge until exact-head checks pass.


## Finance — Discounts and refunds (implemented and merged)
- Order-level and item-level fixed/percentage discounts, Manager-only, pre-completion, with reasons and full audit details.
- Append-only partial/full refund records for completed paid orders; cumulative refunds cannot exceed the amount collected. Refunds do not automatically restore Inventory or reverse ingredient COGS.
- Finance reporting separates gross subtotal, discounts, net sales after discounts and refunds.
- Backend PR #82 and frontend PR #108 merged; exact-head CI passed.

## Finance discount/refund retry safety (implemented and merged)
- Caller-generated request UUIDs and persisted payload fingerprints prevent duplicate application on retries; changed-payload key reuse returns HTTP 409.
- PostgreSQL V37 and SQLite V31 migrations; frontend preserves the key across retries of the same payload.
- Backend PR #83 and frontend PR #109 merged; CI passed.

## Auditable discount reversals (implemented and merged)
- Manager can reverse an original order/item discount before completion using a reason. The original remains immutable; a linked compensating row records the reversal.
- One reversal per original discount; reversal requests are idempotent and reject changed-payload reuse.
- PostgreSQL V38 and SQLite V32 migrations.
- Backend PR #84 and frontend PR #110 merged. Post-merge backend verify and frontend build/deploy workflows passed.
- Local Windows SQLite and browser end-to-end testing has intentionally been deferred until the user requests the local test phase.

## Finance milestone update — Discounts and Refunds complete (2026-12-31)

This update supersedes earlier entries in this document that describe discount/refund retry protection or discount reversals as in progress or pending.

- [x] Manager-authorized order-level and item-level fixed/percentage discounts, reason capture, decimal-safe validation, and immutable audit history.
- [x] Append-only partial/full refunds for completed paid orders, capped at the amount actually collected; refunds do not automatically restore stock or reverse ingredient COGS.
- [x] Finance reporting separates gross subtotal, discounts, net sales after discounts, and refund activity.
- [x] Discount/refund retries are idempotent: the same request ID and payload do not duplicate a financial event; changed-payload reuse is rejected.
- [x] Auditable discount reversals are compensating records linked to the original discount. Original records remain intact; each discount can be reversed at most once and only before completion.
- [x] Backend PRs #82, #83, #84 and frontend PRs #108, #109, #110 are merged to main.
- [x] Post-merge backend CI passed on commit `db934692efe1bf8dae70c07afbf3073021b8c636`; frontend build and GitHub Pages deployment passed on commit `a8bfc883425819dd0e6991c495afb4baf8a7d066`.
- [ ] Local Windows SQLite and browser workflow verification is intentionally deferred to the owner's later test session. Do not mark local verification complete until the owner reports the results.

**Next Finance development milestone:** Tax and Tips. Keep tax configuration optional and distinguish not configured/not assessed from a genuine zero rate. Preserve explicit tax/tip amounts and currency; do not infer statutory rates or rewrite historical transactions.


## Tax and Tips — implementation in progress (2026-12-31)

- Add Manager-controlled optional café-wide tax configuration with a named rate, explicit 0% support, and inclusive/exclusive menu-price treatment. No statutory rate is assumed.
- Snapshot tax configuration on each new order. Later configuration changes must not rewrite existing orders.
- Recalculate order tax and payable total after discounts and auditable discount reversals, using decimal-safe arithmetic.
- Record tips separately during the existing paid order-completion interaction; tender amount must equal the payable order total plus the tip. Unpaid completions cannot record tips.
- Allocate partial refunds proportionally across sales, tax and tips, and report tax/tip refunds separately.
- Keep orders operational when tax is not configured; expose NOT CONFIGURED separately from an assessed 0% rate.
- Initial implementation supports one café-wide rate for all menu items. Multiple tax classes and per-item/category rates remain a future extension.
- Backend PR #86 contains the API, schema, order snapshots, tip recording, refund allocation and integration tests. Frontend branch adds the Manager Finance tax settings panel, tip capture and separate tax/tip reporting display.
- Automated CI and final review are pending. Local Windows SQLite/browser testing is intentionally deferred until the owner requests the local test checklist.


## Tax and Tips — initial implementation merged (2026-12-31)

- Backend PR #86 merged to `main` as `bd57916e0121289609e7d0f79861cf5d9c4b0214`; frontend PR #112 merged to `main` as `1cd947a5b4050ef6b1b8b143eb887d35421eca4f`.
- Exact-head pre-merge CI passed in both repositories. Frontend post-merge GitHub Pages build/deployment passed. Backend post-merge CI run #52979810884 was still in progress at the time of this update.
- Implemented optional Manager-controlled café-wide tax configuration, inclusive/exclusive price treatment, explicit 0% support, and immutable per-order tax snapshots.
- New orders use the tax configuration active at order creation; changing settings does not rewrite existing orders. Discounts and reversals recalculate the tax and payable total.
- Tips are recorded separately during paid order completion. Tender amount must equal order total plus tip; unpaid completion cannot record a tip.
- Partial refunds allocate their tax and tip components proportionally; Finance reports tax, tips, tax refunds and tip refunds separately.
- Tax remains unconfigured by default; no statutory rate is assumed. The first release applies one café-wide rate to all menu items. Multiple tax classes and per-item/category rates remain future enhancement work.
- Local Windows SQLite and browser verification is intentionally deferred. Do not mark those scenarios locally tested until the owner reports results.


## Finance milestone — Tax and Tips complete (2026-12-31)

- Backend PR #86 and frontend PR #112 implemented optional café-wide tax configuration, inclusive/exclusive pricing, per-order tax snapshots, paid-order tip capture and separate tax/tip refund reporting.
- Backend PR #87 and frontend PR #113 corrected tax-assessment reporting: an unconfigured tax rate is not treated as an assessed 0% rate or described as tax-excluded net sales.
- All four PRs are merged to main. Backend post-merge CI passed on `2f8041f3803009b5bd7fa3adf98083136faef023` (run 52981440238); frontend post-merge build/deployment passed on `e25b881fe3f65fc4d58fc28b830844d27925964a` (run 52981455989).
- Local Windows SQLite/browser verification remains deferred.

## Finance milestone — Profitability Reporting (in progress, 2026-12-31)

- Backend PR #88 and frontend PR #114 add aggregate ingredient contribution reporting inside the existing Finance workspace; no new sidebar item.
- Sales currency is captured immutably on new orders. PostgreSQL V40 and SQLite V34 backfill historical order currency from the audited base-currency change timeline and current settings.
- Report sales after discounts, tax and refunds, recorded ingredient COGS by its actual currency, and fully costed order coverage. Refunds are attributed to the original order currency and included by refund-recorded date.
- Ingredient contribution is calculated only when tax is assessed for all relevant sales/refunds, every completed order is fully costed, currency history is consistent, and sales and COGS currencies match. No FX is inferred.
- The metric is ingredient contribution, not net profit; operating expenses, labour, rent and overheads are not deducted.
- Per-item/per-category contribution is intentionally not claimed because current COGS is recorded at order level and cannot safely be allocated to individual menu lines.
- Automated CI is in progress. Local Windows SQLite/browser verification is intentionally deferred.


## Finance milestone — Profitability Reporting merged (2026-12-31)

- Backend PR #88 merged to `main` as `38fe0c39de8d70695d38bc03c0f9de88556f8303`; frontend PR #114 merged as `26fbd53510eec3c200db73e9da78fd1cd74db6dc`.
- Exact-head pre-merge CI passed: backend run 52983457314 and frontend run 52983010168. Frontend post-merge build and GitHub Pages deployment passed in run 52983824901. Backend post-merge CI passed in run 52983810792.
- New orders snapshot the base sales currency under the same settings-row lock used by base-currency changes. PostgreSQL V40 and SQLite V34 backfill existing order currency from the audited currency-change timeline and current base-currency settings.
- Finance now reports net sales after discounts and sales refunds, recorded ingredient COGS by currency, fully costed order coverage, and ingredient contribution by currency.
- Contribution is only calculated when tax/refund tax is assessed, COGS is fully posted, currency history is consistent, and sales currency equals COGS currency. No FX is inferred.
- This is ingredient contribution, not net profit; operating expenses, labour, rent and overheads are not deducted. Per-item/per-category contribution remains deferred because COGS is recorded at order level.
- Local Windows SQLite/browser verification remains deferred.

**Next Finance milestone:** Accounting and Financial Statements. Begin with a controlled general-ledger foundation; do not publish formal statements until opening balances, source mappings, balanced journals, reversals and period controls are reliable.


## Finance milestone — Expenses integration merged (2026-12-31)

- Add a date-range expense report to the existing Finance workspace; do not create a new sidebar item.
- Group expense bills by incurred date, currency and category. Report net, tax and gross amounts, bill counts, current paid-to-date and outstanding balances, and overdue balances.
- Report actual payments separately by payment-recorded date, currency and payment method. A payment made in the selected period is not confused with an expense incurred in that period.
- Keep all totals separated by currency. Do not infer FX rates or combine currencies.
- Keep expense records separate from ingredient contribution because categories may overlap with ingredient COGS. Do not calculate net profit or subtract expenses from COGS in this increment.
- Backend PR #89 merged to main as `a74ae3881a86f6f68d8d09c3d908bb687164416b`; exact-head CI run #52985263139 passed and post-merge backend CI run #52987017332 passed.
- Frontend PR #115 merged to main as `b41d13bf5aed74516f5a0d48dd6f18d248dd3edd`; exact-head CI run #52984897661 passed and post-merge GitHub Pages build/deployment run #52987116856 passed.
- Automated backend and frontend checks passed after merge. Local Windows SQLite/browser verification remains deferred by request.


## Accounting ledger foundation — merged (2026-12-31)

- Backend PR #91 merged to main as `670f05b11a5efe6de135c0a93eccfd204b9c5020`; exact-head CI passed on `328a4d00d57285630b79a3a371010a19a418cf18` (run 52991081212).
- Added PostgreSQL V41 and SQLite V35 schema for chart of accounts, journal entries and journal lines.
- Manager-only APIs support account listing/creation/deactivation, journal drafts, posting and immutable reversals.
- Journal posting enforces balanced debit/credit totals, one currency, active accounts and currency restrictions. Reversals create linked compensating entries; original posted journals remain immutable.
- Request IDs and payload fingerprints protect journal creation/reversal retries from duplicate posting.
- Local Windows SQLite/browser verification remains deferred. No automatic source posting or financial statements are implemented yet.
- Next: frontend ledger workspace, then opening balances and account mappings (Stage B); source posting, period controls and statements remain later stages.


## Accounting — Stage B backend and frontend controls merged (2026-12-31)

- Added SQLite V36 and PostgreSQL V42 migrations for append-only account mapping versions and opening balance batches.
- Opening balances are explicit, evidence-backed and posted as one balanced journal per currency. The optional offset must be an active Equity account; repeated batches and changed-payload retries are rejected.
- Source mappings are append-only, effective-dated, reasoned and Manager-audited. Mapping key/account type compatibility is enforced; current mapped accounts cannot be deactivated.
- Mapping history and effective-date lookup endpoints are included. No automatic source posting is enabled by mappings alone.
- Backend PR #93 and frontend PR #119 are merged. Exact-head CI passed in both repositories; backend post-merge CI passed (run 53007754522), and frontend post-merge workflow is pending. Local SQLite/browser testing remains deferred.



## Accounting — Stage C1 sales/tender backend merged (2026-12-31)

- Added SQLite V37 and PostgreSQL V43 migrations for source posting identity/status and append-only attempt history.
- Order completion and refund recording now call the accounting source adapter in the same transaction. Missing mappings or unassessed tax are recorded as BLOCKED rather than silently posting incorrect journals or preventing the operational workflow.
- Paid sales post tender clearing; unpaid completions post receivables. Revenue, discounts, assessed tax and tips are separated. Refunds post separately after the original sale journal.
- Manager APIs expose source posting status, attempts and retry. Retries reuse source identity and cannot create duplicate journals.
- Backend PR #94 merged as `67d068f0b33e3cb040700286f838bbfa11c63e66`; exact-head CI passed (run 53009358285). Post-merge CI passed on main commit `20e71978f68a83b1b1d7d9a3970d8ade1a14cf0e` (run 53009924235). Manager UI and local SQLite/browser testing remain outstanding.



## Accounting — Stage C2a actual inventory sale issues and COGS merged (2026-12-31)

- [x] On completed orders, read immutable `SALE_ISSUE` valuation events and post one balanced journal per order: debit `INGREDIENT_COGS`, credit `INVENTORY_ASSET`.
- [x] Calculate the journal from actual valuation-event value deltas only. Never use order-level COGS totals for this journal because those totals can include estimated shortage costs without a corresponding inventory asset reduction.
- [x] If an order has no valued physical issue, record an EXCLUDED source outcome; estimated shortage cost is not credited against Inventory.
- [x] If either account mapping is missing/inactive/currency-incompatible, record BLOCKED with an append-only attempt and allow Manager retry after correcting mappings. Order completion and physical stock issue remain operational.
- [x] Retry inventory costing after a recoverable PENDING result and automatically post its resulting actual valuation events.
- [x] Add SQLite V38 and PostgreSQL V44 source-type migrations, preserving existing source-posting and attempt history while allowing inventory COGS source events.
- [x] Backend PR #95 merged as `2b628f8f02c7b6ecdef6af91831b6f685ea116c3`; exact-head CI passed on `49e5b1a2b9ac67219c89e1a423627d85c18b5d31` (run 53011817900). Post-merge backend CI passed on main commit `2b628f8f02c7b6ecdef6af91831b6f685ea116c3` (run 53012102811).
- [x] Frontend PR #121 merged as `6006c8d386792aa13e2bcf04ab20c6d6559cbaa6`; exact-head CI passed (run 53011604587) and post-merge frontend workflow passed (run 53011869349).
- [ ] Local Windows SQLite/browser verification remains deferred.
- [ ] Stage C2b: post other valued inventory events (receipts, waste, count adjustments and evidence-backed count gains) with explicit offset mappings. Opening valuation must be represented by the opening-balance batch; transfers must not change total inventory value; base-currency revaluation needs an explicit accounting policy before posting.


## Accounting — Stage C2b Inventory valuation event wiring (backend PR in progress, 2027-01-01)

- Added PostgreSQL V45 and SQLite V39 migrations to allow `INVENTORY_ADJUSTMENT` source events while copying all existing source-posting and attempt-history rows forward.
- The existing `AccountingInventoryAdjustmentPostingService` is now wired into `InventoryValuationService` so each saved priced receipt, waste and stock-count valuation event is offered to the ledger adapter in the same transaction.
- Priced receipts debit Inventory Asset and credit Inventory Receipt Clearing; valued waste/count reductions debit Inventory Shrinkage and credit Inventory Asset; evidence-backed count gains use the configured adjustment-gain account.
- Existing actual SALE_ISSUE COGS posting remains separate. Estimated shortage COGS is not posted as an Inventory Asset reduction. Location transfers do not change total Inventory value and do not create GL journals.
- Added backend integration coverage for priced receipt posting, same-request retry idempotency, waste posting, and transfer exclusion.
- Exact-head CI is pending. Local Windows SQLite/browser testing remains deferred.



## Supplier payment accounting postings — implementation in review (2027-01-01)

- Recorded supplier payments now create an idempotent ledger source event and attempt a balanced journal: debit `SUPPLIER_PAYABLE`, credit `SUPPLIER_CASH`. Payment journals are blocked until every allocated supplier invoice has a posted `SUPPLIER_INVOICE` source journal, preventing the payable ledger from being reduced before the liability is recognized.
- Posting uses the payment's immutable amount, date, currency, supplier and invoice allocations. It rejects unsupported or inconsistent allocation evidence and never infers FX.
- Missing/inactive/wrong-currency mappings produce a visible `BLOCKED` source-posting outcome without preventing the supplier payment record. Manager retry uses the existing source-posting retry endpoint and is safe after a successful post.
- Added matching PostgreSQL V46 and SQLite V40 migrations to extend source-type/event-type constraints while copying existing posting and attempt history unchanged.
- Integration coverage added for blocked-then-retried posting, journal balance and duplicate retry protection. Exact-head CI is rerunning; local SQLite/browser testing remains deferred.


## Supplier invoice accounting recognition — merged (2027-01-01)

- Recording a supplier invoice now creates an idempotent SUPPLIER_INVOICE source posting. Recognition is intentionally evidence-gated.
- Invoice line quantities are allocated against receipt quantities in FIFO order. Recognition requires each allocated receipt to be POSTED_VALUED, its matching Inventory receipt-clearing journal to be POSTED, its actual unit cost to match the invoice, and its base currency to match the invoice currency.
- The invoice subtotal must equal the allocated receipt valuation exactly. The journal debits Inventory Receipt Clearing and credits Supplier Payable; it does not debit Inventory Asset again.
- Drafts, voids, discrepancies, unreceived/unvalued receipts, missing receipt journals, currency mismatches and non-zero tax are recorded as BLOCKED. Non-zero tax is held until an explicit recoverable/non-recoverable tax policy and mapping exists.
- Manager retry is wired through the existing Accounting source-posting endpoint. Supplier payments continue to require a POSTED invoice journal first.
- Integration coverage added for the blocked unvalued-receipt case and for the supplier-payment prerequisite. PR #105 exact-head CI #53127573048 and post-merge CI #53127850430 passed; local Windows SQLite/browser testing remains deferred.


## Accounting update — supplier invoice recognition merged (2027-01-01)

- Backend PR #105 is merged to `main` as `51671bab88e6fd07feb8ba96f740a2222fd6387d`.
- Exact-head CI #53127573048 and post-merge backend CI #53127850430 both passed.
- Recorded supplier invoices now recognize Supplier Payable only when FIFO receipt allocation, actual receipt costs, receipt valuation currency, and the corresponding posted Inventory Receipt Clearing journal all reconcile. Unsupported tax or evidence remains visibly BLOCKED.
- Supplier payment accounting PR #104 is already merged; payment journals require the allocated invoice liabilities to be posted first.
- Local Windows SQLite/browser testing remains deferred.

## Accounting update — expense postings merged (2027-01-01)

- Backend PR #106 merged to `main` as `3ba2e65dafc617fa7506e9af560d03d89008f813`; exact-head CI #53128540235 and post-merge CI #53139397622 passed.
- Bill posting uses category expense mapping (or the explicit operating-expense fallback) against Expense Payable; payment posting reduces Expense Payable and credits the method-appropriate cash/clearing account.
- A payment is BLOCKED until its bill posting is POSTED. Missing mappings can be corrected and retried safely.
- Tax-bearing expense bills are intentionally BLOCKED until tax account treatment is explicit.
- Backend integration tests and PostgreSQL/SQLite source-type migrations passed in exact-head CI. Local Windows SQLite/browser testing remains deferred.
- Local Windows SQLite/browser testing remains deferred.


## Accounting update — supplier credit-note posting merged (2027-01-01)

- Supplier credit note recording is now connected to the accounting source ledger.
- A credit note can post only after its supplier invoice has a POSTED accounting journal and the currency/supplier relationship is consistent.
- Tax-free credit notes debit Supplier Payable and credit the manager-mapped `SUPPLIER_CREDIT_NOTE_ADJUSTMENT` account. Missing mapping is visibly BLOCKED and can be retried.
- Non-zero tax remains BLOCKED. Credited quantities do not automatically reverse inventory; physical returns require separate stock movements and valuation postings.
- PostgreSQL V48 and SQLite V42 extend source-posting constraints. Integration test covers missing mapping, safe retry, balanced journal and duplicate retry protection.
- Backend PR #107 merged to `main` as `9aa17f749bc486615bf0fc6e3cacd89cb29ec0ff`; exact-head CI #53139899860 passed. Post-merge CI #53140234991 was still running at the time of this status update. Local Windows SQLite/browser testing remains deferred.


## Accounting update — supplier payable reconciliation (backend implementation in progress, 2027-01-01)

- Added the Manager-authenticated read-only endpoint `GET /api/v1/staff/finance/accounting/payables/reconciliation?asOfDate=YYYY-MM-DD`.
- Posted subledger totals include only supplier invoices, credit notes and payments whose source posting status is POSTED. Missing and BLOCKED source postings appear in a separate pending list and do not silently change the posted subledger.
- GL control-account totals use the `SUPPLIER_PAYABLE` mapping effective on each journal's effective date. Liability balance is calculated as credits less debits.
- Currencies are never combined. The response reports each currency separately, supplier-level posted balances, GL/subledger totals, difference and RECONCILED / DIFFERENCE / UNMAPPED status.
- Added an integration test that reconciles a posted EUR 12.50 supplier invoice and EUR 5.00 credit note to a EUR 7.50 Supplier Payable GL balance.
- Exact-head CI and code review are pending; this is not yet merged. UI, persisted reconciliation history and export are still outstanding. Local Windows SQLite/browser testing remains deferred.


## Accounting update — supplier payable reconciliation history (implementation in progress, 2027-01-01)

- Added append-only reconciliation snapshots. Each capture freezes the as-of result, currency-level subledger/GL totals, supplier balances, pending source-posting evidence and accounting-basis description as JSON.
- Capture metadata stores the requested as-of date, capture timestamp and authenticated actor. Later ledger or mapping changes do not rewrite existing snapshots.
- Added endpoints:
  - `POST /api/v1/staff/finance/accounting/payables/reconciliation/snapshots?asOfDate=YYYY-MM-DD` captures a snapshot.
  - `GET /api/v1/staff/finance/accounting/payables/reconciliation/snapshots` lists the latest 100 captures.
  - `GET /api/v1/staff/finance/accounting/payables/reconciliation/snapshots/{id}` retrieves a frozen result.
- Added PostgreSQL V49 and SQLite V43 migrations, plus integration coverage for capture/list/detail/not-found behavior.
- Exact-head CI and review are pending. Frontend history UI and CSV export remain outstanding. Local Windows SQLite/browser testing remains deferred.
 

## Accounting update — payable reconciliation edge-case coverage (in progress, 2027-01-01)

- Added an integration scenario with a historical Supplier Payable account mapping followed by a new effective mapping; journals on either side of the change are attributed to the appropriate mapped control account.
- Added EUR and USD journal evidence and assertions that the API returns separate currency buckets without FX conversion or cross-currency aggregation.
- Date-cutoff assertions verify that a prior as-of date excludes later-dated journals.
- Exact-head CI pending; local Windows SQLite/browser verification remains deferred.

- Expanded reconciliation integration coverage: mapping versions are created prospectively (the API correctly rejects backdated changes), with journals before/after the effective-date boundary; added explicit UNMAPPED liability and manual-journal DIFFERENCE scenarios.


## Accounting — controlled Trial Balance foundation (backend implementation in progress, 2027-01-01)

- Added a Manager-only as-of-date Trial Balance endpoint over POSTED general-ledger journals. Drafts and later-effective entries are excluded.
- Account balances are netted to debit or credit side and grouped by currency; no FX conversion or cross-currency totals are produced.
- Each currency reports posted journal count, debit/credit balance totals, difference and a balanced indicator. The accounting-basis text explicitly states that this is a posted-ledger view and does not certify complete operational source mapping or statutory statements.
- Added integration coverage for EUR/USD separation, balanced totals, exclusion of drafts and future-effective journals. Exact-head CI and frontend presentation remain pending; local SQLite/browser verification is deferred.



## Accounting — controlled Trial Balance merged (2027-01-01)

- Backend PR #112 merged to `main` as `cbc1d82f012ff70243013704fc1ebdea39d6b34f`.
- Exact-head backend CI run #53143535747 passed; post-merge backend CI run #53144096964 is still running.
- Manager-only endpoint: `GET /api/v1/staff/finance/accounting/trial-balance?asOfDate=YYYY-MM-DD` (date optional; defaults to UTC current date).
- Report includes posted journals through the effective-date cutoff, account debit/credit balances, per-currency totals and explicit accounting-basis limitations. Drafts and future-effective journals are excluded; no cross-currency total is calculated.
- Frontend panel merged in frontend PR #137. GitHub Pages deployment run #53144112166 passed.
- Local Windows SQLite/browser verification remains deferred.


## Accounting — expense tax treatment (implementation branch, 2027-01-01)

- Added per-expense tax treatment: NONE, RECOVERABLE or NON_RECOVERABLE.
- Recoverable tax is posted to an explicitly mapped asset account; non-recoverable tax is included in the operating expense amount. Gross payable remains net plus tax.
- Missing treatment on tax-bearing expense bills remains BLOCKED; no tax classification is inferred.
- PostgreSQL V50 and SQLite V44 add the persisted field with a safe NONE default for existing rows.
- Integration tests cover both explicit treatments and the unspecified blocked path. Backend PR #115 merged as `3b009b504eb91e67ac1624b2820aae66c577dfb6`; exact-head CI #53144960091 and post-merge CI #53145200443 passed.
- Frontend PR #140 merged as `4f9bd3b09dbdd8346124289368b2da317823c01b`; exact-head CI #53145079630 and Pages deployment #53145235670 passed. Supplier inventory invoice tax remains a later, separate item-allocation task.
- Local Windows SQLite/browser verification remains deferred.



## Accounting — explicit expense-bill tax treatment merged (2027-01-01)

- Backend PR #115 merged as `3b009b504eb91e67ac1624b2820aae66c577dfb6`; exact-head CI #53144960091 and post-merge CI #53145200443 passed.
- Frontend PR #140 merged as `4f9bd3b09dbdd8346124289368b2da317823c01b`; exact-head CI #53145079630 and GitHub Pages deployment #53145235670 passed.
- Existing zero-tax bills use NONE; non-zero tax requires explicit recoverable/non-recoverable selection. Recoverable tax is posted to the mapped PURCHASE_TAX_RECOVERABLE asset; non-recoverable tax is included in expense cost.
- Supplier inventory invoice/credit-note tax remains separate follow-up work because non-recoverable tax must be allocated into Inventory valuation.
- Local Windows SQLite/browser verification remains deferred.


## Accounting — supplier invoice tax treatment (implementation branch, 2027-01-01)

- Supplier invoice API now records taxTreatment as NONE, RECOVERABLE or NON_RECOVERABLE; tax-bearing invoices require an explicit choice. Historical non-zero-tax invoices migrate to UNSPECIFIED and are not guessed.
- Recoverable invoice tax debits the mapped PURCHASE_TAX_RECOVERABLE asset separately from receipt clearing; payable is credited for subtotal plus tax.
- Recoverable supplier credit-note tax reverses that tax asset, with the line credit posted separately. Credit notes inherit the original invoice treatment.
- Non-recoverable tax remains BLOCKED until receipt valuation and already-consumed moving-average stock/COGS can be adjusted consistently. This is intentional safety behavior, not a completed non-recoverable workflow.
- PostgreSQL V51 and SQLite V45 migrations added. Integration tests cover recoverable invoice/credit-note posting and non-recoverable blocking. Backend CI pending.
- Frontend Purchasing invoice form and credit-note warning are in progress on a separate branch. Local Windows SQLite/browser verification remains deferred.


## Accounting — non-recoverable supplier invoice tax allocation (implementation branch, 2027-01-01)

- Non-recoverable supplier invoice tax is now allocated by invoice line and matched receipt overlap. When the linked receipt is fully valued, in the current base currency, and no stock has been issued, wasted, count-reduced or transferred out since that receipt, the tax is capitalized into the Inventory valuation balance using the moving-average pool.
- The supplier invoice journal debits Inventory for the tax and credits supplier payable for the gross invoice. A separate immutable Inventory valuation event records the change but is excluded from separate GL posting to prevent double counting.
- If any stock has moved out after the linked receipt, or the valuation is unvalued/out of sync, the invoice remains BLOCKED. This avoids guessing the split between remaining stock and prior COGS/shrinkage.
- Integration tests added for untouched stock capitalization, pre-recognition consumption blocking and unvalued receipt blocking. CI pending.
- Non-recoverable supplier credit-note tax remains BLOCKED pending a cost-component reversal model; local Windows SQLite/browser verification remains deferred.

## Accounting — receipt cost-component provenance (implementation branch, 2027-01-01)

- Added an immutable inventory_receipt_cost_components ledger. Each component is linked to the physical receipt operation and its own immutable valuation event.
- Priced supplier receipts now create a RECEIPT_BASE_COST component. Capitalized non-recoverable supplier invoice tax creates a separate NON_RECOVERABLE_SUPPLIER_TAX component linked to the original receipt.
- Added PostgreSQL V53 and SQLite V47 migrations. Both backfill historical RECEIPT_VALUATION events so existing priced receipts retain their cost provenance.
- Component records are append-only provenance; no existing stock valuation, COGS, waste or transfer behavior has been changed in this increment.
- Next: record immutable component allocations for sale issues, waste/count reductions and transfers, then use those allocations to split later invoice tax and supplier credit-note reversals between remaining stock and previously recognized costs.
- Backend PR #120 is open. Exact-head CI run #53156450723 was still running at the last check; do not merge until it passes. Local Windows SQLite/browser verification remains deferred.
