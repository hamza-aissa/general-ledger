# Accounting model and business rules

[Back to README](../README.md) · [Architecture](architecture.md) · [REST API](api.md)

## The role of the GL

The general ledger records the accounting consequences of other ERP modules. For example, a purchase of equipment paid by bank transfer creates two movements:

| Code | Account | Debit | Credit |
| --- | --- | ---: | ---: |
| 1510 | Equipment | 1,000.000 | 0.000 |
| 1120 | Bank | 0.000 | 1,000.000 |

The total debit must equal the total credit. The originating module is responsible for calculating what to post. The GL protects the accounting record rather than applying purchasing, sales, tax or payroll calculations.

## Chart of accounts

A chart is a tree of summary (grouping) accounts and posting (leaf) accounts. Only active posting accounts receive journal lines. Summary balances aggregate descendants.

```mermaid
flowchart TB
    COA["Chart of accounts"]
    COA --> A["1000 Assets"]
    COA --> L["2000 Liabilities"]
    COA --> E["3000 Equity"]
    COA --> R["4000 Revenue"]
    COA --> X["5000 Expenses"]
    A --> CA["1100 Current Assets"]
    A --> NA["1500 Non-current Assets"]
    CA --> B["1120 Bank"]
    NA --> EQ["1510 Equipment"]
    L --> CL["2100 Current Liabilities"]
    CL --> AP["2110 Accounts Payable"]
    E --> C["3100 Capital"]
    R --> S["4100 Sales"]
    X --> O["5200 Operating Expenses"]
    O --> Rent["5220 Rent"]
    classDef posting fill:#e3f3e9,stroke:#38855c,color:#163f2b
    class B,EQ,AP,C,S,Rent posting
```

Green nodes are posting accounts; the diagram shows a subset of the 31 seeded accounts. The complete chart is in [StarterChartOfAccounts.java](../src/main/java/com/erp/ledger/adapter/out/bootstrap/StarterChartOfAccounts.java).

| Field | Meaning |
| --- | --- |
| id | Stable technical identifier (UUID for newly created accounts) |
| code | Unique accounting code, represented as a string |
| name | Display name |
| type | ASSET, LIABILITY, EQUITY, REVENUE or EXPENSE |
| parentId | Parent summary account ID, null for roots |
| kind | SUMMARY or POSTING |
| active | Eligibility for new postings (for posting accounts) |

The starter convention uses ranges 1000–1999 assets, 2000–2999 liabilities, 3000–3999 equity, 4000–4999 revenue, 5000–5999 expenses. It is illustrative, not a universal legal numbering system. Seed IDs coincide with codes; newly created account IDs do not. The tree validates unique IDs and codes, parent existence and type, and absence of cycles.

### Guided creation (no AI)

The caller provides a name and answers the questionnaire. The parser maps answers to a fixed rule, selects the appropriate parent, and allocates the first free code from a safe range in steps of ten.

```mermaid
flowchart TD
    Start["Account name + nature"] --> N{"What does the account track?"}
    N -->|RESOURCE| A{"Current or non-current?"}
    N -->|OBLIGATION| B{"Current or non-current?"}
    N -->|OWNERS_INTEREST| C["3000 Equity"]
    N -->|EARNED_INCOME| D["4000 Revenue"]
    N -->|SPENT_COST| E{"Direct or operating cost?"}
    N -->|UNSURE| Stop["Reject and request accountant review"]
    A -->|CURRENT| A1["1100 Current Assets"]
    A -->|NON_CURRENT| A2["1500 Non-current Assets"]
    B -->|CURRENT| B1["2100 Current Liabilities"]
    B -->|NON_CURRENT| B2["2500 Non-current Liabilities"]
    E -->|DIRECT_COST| E1["5000 Expenses"]
    E -->|OPERATING_COST| E2["5200 Operating Expenses"]
    A -->|UNSURE| Stop
    B -->|UNSURE| Stop
    E -->|UNSURE| Stop
    C & D & A1 & A2 & B1 & B2 & E1 & E2 --> V{"Active matching summary parent?<br/>Unique sibling name?<br/>Free code available?"}
    V -->|Yes| Save["Create active posting account"]
    V -->|No| Stop
```

| Nature | Detail | Parent | Code allocation range |
| --- | --- | --- | --- |
| RESOURCE | CURRENT | 1100 | 1110–1490 |
| RESOURCE | NON_CURRENT | 1500 | 1510–1990 |
| OBLIGATION | CURRENT | 2100 | 2110–2490 |
| OBLIGATION | NON_CURRENT | 2500 | 2510–2990 |
| OWNERS_INTEREST | NONE | 3000 | 3100–3990 |
| EARNED_INCOME | NONE | 4000 | 4100–4990 |
| SPENT_COST | DIRECT_COST | 5000 | 5100–5190 |
| SPENT_COST | OPERATING_COST | 5200 | 5210–5990 |

The range ends are inclusive; existing codes are skipped. These are simplified classification rules, not substitutes for an accountant when dealing with unusual transactions, regulated reporting or jurisdiction-specific requirements.

## Direct posting

A journal header identifies the posting, date, currency, request ID, source and reference; the lines contain account IDs and amounts.

Rules:

- At least two lines; total debit equals total credit.
- Each line has exactly one strictly positive debit or credit and zero on the other side. No negative monetary fields.
- Lines reference existing active posting accounts.
- The date lies in an explicitly open accounting period.
- Currency matches the ledger currency; values must be representable at its minor-unit precision.
- All lines and the header are saved atomically.
- There is no draft or approval workflow and no update/delete API for posted journal entries.

Amounts use `BigDecimal` rather than floating point. Values are normalized without rounding; for TND, for example, 1.234 is valid and 1.2345 is rejected.

### Idempotency

A `requestId` identifies a posting operation across ordinary and reversal operations. A matching retry returns the already posted entry, even after its accounting period has closed. Reusing that request ID with changed content returns a conflict. Numerically identical amounts compare equal regardless of trailing zeros; line order is part of the comparison. `sourceModule` and `reference` are separate business metadata, not unique posting keys.

### Accounting periods

```mermaid
stateDiagram-v2
    [*] --> OPEN: Create with OPEN status
    [*] --> CLOSED: Create with CLOSED status
    OPEN --> CLOSED: Close period
    note right of CLOSED
        New postings rejected.
        Historical entries included in reports.
        Reopening is not implemented.
    end note
```

Both date boundaries are inclusive. Periods cannot overlap. Gaps are allowed, but new postings into a gap are rejected. A monthly template creates all twelve periods in a year with the requested initial status.

### Reversal

A wrong posting is corrected by a full reversal and, if needed, a separate new posting. The reversal swaps debit and credit per original line and links to the original entry. The date must not precede the original posting and must be in an open period. A nonblank reason is required. Reversing a reversal or reversing the original twice is rejected. Reversal lines must still reference active posting accounts.

```mermaid
flowchart LR
    O["Original entry<br/>Equipment Dr 1,000<br/>Bank Cr 1,000"] --> R["Full linked reversal<br/>Equipment Cr 1,000<br/>Bank Dr 1,000"]
    R --> C["Separate corrected entry<br/>Equipment Dr 800<br/>Bank Cr 800"]
    C --> N["Net equipment increase 800"]
```

## Reports

The trial balance, detailed account ledger and range journal are tenant-scoped and accept inclusive date bounds, include historical postings in closed periods and use the company ledger currency. The range journal returns original posting receipts and journal lines, retaining reversal references.

- **Trial balance:** all accounts, hierarchy depth, opening signed balance, in-range debits/credits and closing signed balance. Summary nodes roll up descendants; only posting accounts enter global totals to prevent double counting.
- **Detailed ledger:** one posting account or a summary account and its posting descendants, showing original movements, references, source, reversal link and running signed balance.

Signed balances use `debit - credit`; a negative balance is a credit balance, not automatically a business loss. Opening = all prior dated movements. Closing = opening + in-range debits − in-range credits. Entries after the report end are excluded. Same-day detail is sorted by entry ID then original line order, not actual posting time.

### Reading and further reference

- [U.S. OJP chart of accounts example](https://www.ojp.gov/sites/ojp/files/media/document/51577_ovc_fmrc_guide_sheet_chartaccounts_v02_release_508.pdf) — example five-range convention.
- [IAS 1 presentation of financial statements](https://www.ifrs.org/content/dam/ifrs/publications/pdf-standards/english/2022/issued/part-a/ias-1-presentation-of-financial-statements.pdf) — background on current/non-current distinctions; this project does not claim IFRS or statutory compliance.
