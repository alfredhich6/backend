# Accounting and Financial Statements — General Ledger Foundation

Status: architecture gate for the first Accounting milestone (2026-12-31).

## Purpose

Introduce a controlled, auditable general ledger without presenting formal financial statements from incomplete or ambiguously classified operational data. The existing Finance reports remain operational reports until the ledger, source mappings, opening balances, and period controls are verified.

## Current source-system boundaries

The current application has several useful but distinct records:

- Completed orders snapshot sales currency, discounts, tax assessment, tips, tender and refund allocations.
- Inventory valuation events record stock value movements in the configured base currency.
- Order-level inventory costing records COGS coverage and currency. The current profitability report can include estimated shortage cost; that estimate is not necessarily a physical inventory asset movement.
- Supplier invoices, credits and payments are recorded in Purchasing with their source currency.
- Expense bills and their append-only payments are recorded separately, also in their source currency.
- Daily cash closeouts are till-reconciliation snapshots, not a second source of sales revenue.

These records must not be collapsed into a single total or posted twice.

## Ledger invariants

1. Every posted journal entry has at least two lines and balances exactly: total debits equal total credits in the journal currency.
2. A journal entry uses one ISO currency only. Cross-currency journals require an explicit, evidenced FX transaction and balancing treatment; the system never infers an exchange rate.
3. Posted entries and their lines are immutable. Corrections use a separately posted reversal linked to the original entry, followed by a corrected entry when appropriate.
4. Drafts are not included in ledger balances or statements.
5. Every posted journal records its effective date, posting timestamp, actor, description, source type/reference, and an idempotency key/fingerprint where generated from an operational source.
6. Source posting is idempotent. Retrying the same source event cannot create a second journal; reusing a request key with different content is rejected.
7. Account codes are unique. Accounts have an explicit account type and normal balance. Deactivated accounts remain in history and cannot receive new postings.
8. No journal may post to a deactivated account or to an account whose currency restrictions are incompatible with the journal.
9. Period closing is a separate control. A closed period cannot accept new or backdated postings without an explicit, audited reopening/adjustment workflow.
10. All amounts use decimal arithmetic and the currency's supported precision. No floating-point money calculations.

## Initial chart of accounts

The first implementation should provide a Manager-controlled chart of accounts with account code, name, account type (ASSET, LIABILITY, EQUITY, REVENUE, EXPENSE), normal balance, active state, system-account designation, and audit metadata.

A sensible starter chart may be offered as an editable template, but the application must not silently decide the café's tax treatment, expense classification, inventory accounting policy, retained earnings, or opening balances. No account is considered mapped to an operational source merely because its name looks similar.

## Journal workflow

The first ledger API increment should support:

- Listing accounts and journal entries with bounded date filters and pagination.
- Creating a draft journal with a reason/description, effective date, one currency, and at least two debit/credit lines.
- Server-side validation of positive line amounts, exactly one side per line, account eligibility, currency consistency, and balanced totals.
- Posting a draft atomically, recording the authenticated Manager and immutable posting timestamp.
- Reversing a posted journal by creating a new balanced journal with the debit/credit sides swapped and a required reason. Never mutate the original.
- Idempotent posting/reversal requests and conflict responses for changed-payload retries.
- No arbitrary deletion of posted records.

Manual journals are an accounting control surface, not a substitute for source integration. A journal should identify whether it is an opening balance, correction, or other documented manual adjustment.

## Source integration sequence

Do not enable automatic posting until each source has a documented mapping and integration tests proving exactly-once posting:

1. Opening balances: explicit Manager-entered effective date, source/evidence, account-by-account balances, and a balanced opening journal. No balances are inferred from incomplete history.
2. Sales and tenders: recognize revenue, tax liability, tips payable, cash/card/other clearing, unpaid receivables, discounts, and refunds from immutable order snapshots. Refunds must use their recorded allocation between sales, tax and tips. Unassessed tax orders cannot be silently posted as tax-free.
3. Inventory and COGS: post only actual valued stock movements and actual COGS. Estimated shortage COGS must be kept separate and must not credit inventory for stock that was never present or issued. First add a distinct actual-versus-estimated COGS representation if needed.
4. Purchasing: post received inventory only when receipt quantity and actual cost evidence are available; post supplier invoice/AP and credits only through controlled matching. Payments debit AP and credit the appropriate cash/bank clearing account. Preserve source currency and explicit FX evidence.
5. Expenses: post expense bills and payments with a configured account mapping. Do not assume input tax is recoverable; tax classification/recoverability must be explicitly configured or left unposted pending review.
6. Cash closeouts: reconcile cash and external card batch clearing balances. Do not post gross sales again from a closeout snapshot.

Each source posting needs a unique source identity, source event timestamp, accounting effective date, currency, mapping version, and audit trail. Late corrections must use adjustment/reversal entries.

## Financial statement release gates

Do not expose a formal Trial Balance, Profit and Loss, or Balance Sheet as authoritative until all relevant gates pass:

- Opening balances are complete and balanced.
- Required operational source mappings are configured and validated.
- Every in-scope source transaction is either posted, explicitly excluded with a reason, or listed as an unresolved exception.
- No duplicate source postings exist.
- Debits and credits balance for every currency and reporting period.
- Tax, refunds, tips, supplier credits, inventory/COGS, and expense treatment are accounted for consistently.
- Period controls prevent unapproved backdating.
- Reconciliation reports identify unposted events and account/source mismatches.

A trial balance may be provided as a diagnostic only when its scope and unposted exceptions are explicit. It must not be labelled a complete statutory statement while gaps remain.

## Implementation stages

- Stage A: chart of accounts, immutable journal entry/line model, draft/post/reversal lifecycle, idempotency, Manager authorization, and SQLite migrations/tests.
- Stage B: opening balances and source-to-account mapping configuration with audit history.
- Stage C: source posting adapters, one workflow at a time, with exactly-once integration tests.
- Stage D: period controls, reconciliation/exception reporting, and multi-currency-safe trial balance.
- Stage E: Profit and Loss and Balance Sheet only after the release gates above are met.

## Explicit non-goals for Stage A

- No automatic posting of historical orders, expenses, supplier invoices, payments, inventory movements, or closeouts.
- No inferred opening balances, account mappings, FX rates, tax deductibility, or statutory accounting rules.
- No claim of net profit from the existing ingredient contribution metric.
- No deletion or rewriting of operational source records.
