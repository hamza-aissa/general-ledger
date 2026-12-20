# Integrating the ledger into an ERP

[README](../README.md) · [Architecture](architecture.md) · [API reference](api.md) · [Accounting model](accounting.md)

## 1. Responsibility boundaries

The general ledger is an independently deployable posting engine, not an invoice, tax, payroll, or bank-import application. An integrating ERP, such as [Synclera](https://github.com/hamza-aissa/Synclera), owns the source documents, accountant validation, permissions, and business decisions about what to post.

```mermaid
flowchart LR
    subgraph ERP["ERP / trusted backend"]
        Invoice["Invoices"]
        Payment["Payments & allocations"]
        Bank["Bank statements"]
        Fiscal["Tax declarations"]
        Review["Review & correction"]
        Rules["Account mapping and posting rules"]
        Outbox[("Durable posting intents")]
        Invoice --> Rules
        Payment --> Rules
        Fiscal --> Rules
        Review --> Rules
        Rules --> Outbox
    end
    Outbox -->|"Stable request ID + company UUID"| API["Private ledger REST API"]
    subgraph GL["Standalone general ledger"]
        API --> Posting["Posting / reversal use cases"]
        Posting --> Ledger[("Company-isolated journal")]
        Ledger --> Reports["Journal / trial balance / account ledger"]
    end
    Reports --> Reconciliation["ERP reconciliation"]
    Bank --> Reconciliation
```

The division of responsibility makes it possible to reuse the Java module without coupling it to the language or database used by the ERP.

| Concern | Owner |
| --- | --- |
| Who is authorized to act for a company? | ERP authentication, role and company policy |
| What is the economic source and its tax treatment? | ERP document, payment or fiscal domain |
| Which company chart accounts should be used? | ERP/accountant-approved posting policy |
| Is a journal positive, balanced, correctly dated and using postable accounts? | Ledger application/domain |
| Does a retry duplicate a previously posted journal? | Ledger idempotency scoped to company |
| Can the accountant close the period after bank, subledger and fiscal reconciliation? | ERP close workflow; ledger enforces its own calendar |
| What is the posted accounting balance? | Ledger journal and reports |

## 2. Provisioning and secure communication

1. Run the service on a private network. Set a strong, shared, secret `LEDGER_INTERNAL_TOKEN` and database password.
2. Generate or reuse the ERP's canonical, lowercase company UUID. The UUID is a scope identifier, not a credential.
3. The trusted backend validates the user's access to that company, then makes `POST /api/v1/ledger/initialize` with the internal token and company UUID.
4. Read the company ledger currency, provision its open accounting periods, read or extend the chart, and configure source-specific account mappings. The generic starter chart is an illustration, not a jurisdiction-certified chart.
5. Persist the stable company UUID and account IDs in the ERP. Send the headers on every subsequent request. Do not trust a company header directly from an arbitrary client.

Each company has a PostgreSQL schema named `ledger_` followed by its UUID without hyphens. Flyway records that schema's migration history independently; the Java adapter sets the schema on the transaction's connection. Each company has its own currency, journal, chart, calendar, idempotency namespace and settings-row lock. The application currently chooses the currency from runtime configuration during initialization; do not change it for an existing tenant.

The token is shared across the service, not a per-company authorization credential. Its holder can select a company, including creating new schemas. Keep it out of client-side code, repositories and logs. Apply TLS or a private network appropriate to deployment and restrict database access to the service role.

## 3. Accounting workflow example

Illustrative amounts in TND. A 100.000 service invoice is recognized on issuance; a customer pays 80.000, and the accountant allocates it. This example intentionally excludes tax and withholding for clarity. The account IDs are obtained from the actual company chart; create an appropriate customer-advance liability account instead of assuming a particular code.

| Source event | Debit | Credit |
| --- | ---: | ---: |
| Invoice recognition | Accounts receivable 100.000 | Revenue 100.000 |
| Receipt | Bank 80.000 | Customer advance 80.000 |
| Allocation | Customer advance 80.000 | Accounts receivable 80.000 |

After all three postings, the ledger has bank 80.000, open receivables 20.000, revenue 100.000 and no unapplied advance. The ERP maintains the association between the payment and invoice and controls allocation capacity. The ledger only validates and records the balanced commands.

The purchasing flow reverses the receivable/payable logic: purchase recognition debits expense or asset and credits supplier payable; an independent disbursement debits supplier advance and credits bank; allocation debits payable and credits advance.

For actual TVA, RAS, FODEC and other tax logic, an ERP must use verified tax treatment and its configured accounts. The standalone ledger does not infer statutory tax rates or automatically calculate declarations.

## 4. Durable delivery and replay

Do not couple a source-document save and a network call in one pretend distributed database transaction. Persist the approved accounting intent and its immutable payload in the same ERP database transaction as its approval. A worker can retry delivery. This is the transactional-outbox pattern, with the ledger's request ID providing idempotency.

```mermaid
sequenceDiagram
    actor Accountant
    participant ERP
    participant DB as ERP database
    participant Worker
    participant GL as Ledger
    Accountant->>ERP: Approve source event
    ERP->>DB: Store approval + immutable posting command
    DB-->>ERP: Commit
    ERP-->>Accountant: Pending delivery
    Worker->>DB: Read pending intent
    Worker->>GL: POST /journal with stable requestId
    GL->>GL: Validate and persist atomically
    alt Response received
        GL-->>Worker: 201 with entryId
        Worker->>DB: Save confirmed journal reference
    else Response lost
        Worker->>GL: Retry identical company, requestId and payload
        GL-->>Worker: 200 with original entryId
        Worker->>DB: Save confirmed journal reference
    end
```

A changed payload under an existing request ID is a conflict, not an update. Reverse confirmed incorrect entries with a separate stable reversal ID and reason; submit a correcting entry under a new ID. Preserve the original ID and link in the ERP's audit trail. A successful replay may return the original journal even after the period is closed.

## 5. Reporting and closing

- Use date-range journal receipts for export, source tracing and financial audit.
- Use trial-balance posting rows (not summary rollups) to derive management statements without double-counting.
- Use the account ledger's opening/closing balances and individual movement lines to compare against payment records, subledgers and bank statements.
- Perform source and bank reconciliation in the ERP before issuing the ledger's period close request. The ledger rejects new postings into closed periods; it does not know whether an invoice, tax declaration, or bank statement is complete.

The reporting implementation uses a consistent transaction snapshot and computes balances from journals. For large deployments, consider measured optimizations such as indexed range queries and validated reporting projections; do not bypass the journal's immutability or tenant boundaries.

## 6. Upgrade from the initial single-company release

The first release initialized one ledger in the database's default `public` schema. This revision requires explicit company scope and uses independently migrated company schemas. **Existing public-schema accounting data is not automatically transferred.** The updated API also requires the internal token and company header.

For a fresh local experiment, start with a new database or distinct Compose project. For an existing ledger:

1. Back up the database and verify recovery.
2. Map its historical data to the correct ERP company UUID and currency.
3. Design and verify an explicit audited migration or replay strategy on a copy of the database.
4. Reconcile original and target journal totals, account balances, periods, request/reversal IDs and historical references.
5. Move the calling backend to the authenticated API only after the reconciliation succeeds.

Never delete the existing volume to perform an upgrade. Do not silently replay historical journal entries or mix opening balances and replay for the same economic events. No legacy data migration script is provided in this release.

## 7. Testing and verification

- `scripts/test-core.sh`: framework-independent domain/application checks, including balancing, currency precision, account creation, period lifecycle, idempotency, reversals and journal/report ranges.
- `mvn verify`: JUnit and real PostgreSQL/HTTP integration through Testcontainers, including company isolation and internal authentication.
- GitHub Actions runs both suites and checks that the PostgreSQL integration tests did not skip.

The 120 core checks have been verified locally. Full PostgreSQL/HTTP integration was blocked by the local development environment at the time this guide was written; consult the actual CI run before treating the adapter as validated.
