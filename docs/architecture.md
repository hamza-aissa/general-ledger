# Architecture and design

[Back to README](../README.md) · [Accounting model](accounting.md) · [REST API](api.md)

## 1. Ports and adapters

Hexagonal architecture keeps business rules independent from frameworks. Ports are Java interfaces owned by the application. Adapters translate between those ports and outside technologies. Spring Boot is the composition root, not the owner of accounting policy.

```mermaid
flowchart TB
    subgraph External["Outside the business core"]
        Client["Trusted ERP backend"]
        Database[("PostgreSQL")]
    end
    subgraph Adapters["Adapters"]
        Filter["CompanyFilter / CompanyScope"]
        Provisioner["LedgerProvisioner / Flyway"]
        Controller["LedgerController"]
        Persistence["JpaLedgerStore"]
        Memory["InMemoryLedgerStore"]
        Bootstrap["Starter chart and rules"]
    end
    subgraph Application["Application"]
        Inbound["Inbound ports"]
        Services["PostingService<br/>ReversalService<br/>LedgerAdministrationService<br/>LedgerReportingService"]
        Outbound["LedgerStore"]
        Guide["AccountCreationGuide"]
    end
    subgraph Domain["Domain"]
        Journal["JournalEntry / JournalEntryLine"]
        Accounts["Account / ChartOfAccounts"]
        Calendar["AccountingPeriod / AccountingCalendar"]
        Money["LedgerCurrency / LedgerBalance"]
    end
    Client --> Filter --> Controller
    Controller --> Provisioner --> Database
    Controller --> Inbound
    Services -. implements .-> Inbound
    Services --> Outbound
    Services --> Guide
    Services --> Journal
    Services --> Accounts
    Services --> Calendar
    Services --> Money
    Guide --> Accounts
    Bootstrap --> Guide
    Bootstrap --> Accounts
    Persistence -. implements .-> Outbound
    Memory -. implements .-> Outbound
    Persistence --> Database
```

**Dependency rule:** the domain has no dependency on Spring or the persistence layer. The application depends on the domain and its own ports. Adapters depend on those ports and can depend on frameworks. Spring wires the concrete implementations in `LedgerApplication`.

At runtime a service calls `LedgerStore.inTransaction(...)`; dependency injection determines whether that interface is backed by PostgreSQL or an in-memory implementation. The diagram shows dependencies, not chronological execution.

| Boundary | Key classes | Responsibility |
| --- | --- | --- |
| Domain | `JournalEntry`, `Account`, `ChartOfAccounts`, `AccountingCalendar`, `LedgerCurrency` | Accounting state and invariants |
| Inbound ports | `PostJournalEntryUseCase`, `ReverseJournalEntryUseCase`, `LedgerAdministrationUseCase`, `LedgerReportingUseCase` | Application operations and command/results |
| Application services | `PostingService`, `ReversalService`, `LedgerAdministrationService`, `LedgerReportingService`, `AccountCreationGuide` | Orchestration, transactional policies, reports |
| Outbound port | `LedgerStore`, `LedgerStore.Session` | Atomic persistence contract |
| Inbound adapter | `LedgerController`, `LedgerExceptionHandler` | HTTP request conversion and response mapping |
| Tenant boundary | `CompanyFilter`, `CompanyScope`, `LedgerProvisioner` | Authenticate trusted caller, select canonical company UUID, provision its schema |
| Persistence adapters | `JpaLedgerStore`, `InMemoryLedgerStore` | Database or in-memory transaction implementation |
| Bootstrap | `StarterChartOfAccounts`, `StarterAccountCreationRules`, `LedgerApplication` | Example policy, initial data and dependency injection |

## 2. Domain class diagram

Selected attributes and methods from actual Java classes. Relationship arrows marked "by ID" are logical references, not embedded Java object associations. The period and chart are immutable snapshots, not JPA-managed domain objects.

```mermaid
classDiagram
    direction TB
    class JournalEntry {
        +String id
        +LocalDate postingDate
        +String reference
        +String description
        +LedgerCurrency currency
        +List~JournalEntryLine~ lines
        +totalDebit() BigDecimal
        +totalCredit() BigDecimal
        +reversedAs(reversalId, date, reason) JournalEntry
    }
    class JournalEntryLine {
        +String accountId
        +BigDecimal debit
        +BigDecimal credit
    }
    class PostedJournalEntry {
        +String requestId
        +String sourceModule
        +String periodId
        +JournalEntry entry
        +String reversalOf
        +isReversal() boolean
    }
    class LedgerCurrency {
        +Currency value
        +code() String
        +fractionDigits() int
        +normalize(amount) BigDecimal
    }
    class Account {
        +String id
        +String code
        +String name
        +AccountType type
        +String parentId
        +AccountKind kind
        +boolean active
        +acceptsPostings() boolean
    }
    class ChartOfAccounts {
        +findById(id)
        +findByCode(code)
        +childrenOf(parentId)
        +requirePostableAccount(id) Account
        +validatePosting(entry)
        +withAccount(account) ChartOfAccounts
    }
    class AccountingCalendar {
        +monthly(year, initialStatus) AccountingCalendar
        +periodFor(date)
        +requireOpenPeriod(date) AccountingPeriod
        +closePeriod(id) AccountingCalendar
    }
    class AccountingPeriod {
        +String id
        +LocalDate startDate
        +LocalDate endDate
        +PeriodStatus status
        +contains(date) boolean
        +close() AccountingPeriod
    }
    class LedgerBalance {
        +BigDecimal openingBalance
        +BigDecimal periodDebits
        +BigDecimal periodCredits
        +closingBalance() BigDecimal
        +addOpening(line) LedgerBalance
        +addMovement(line) LedgerBalance
    }
    class ReportRange {
        +LocalDate from
        +LocalDate to
        +contains(date) boolean
    }
    PostedJournalEntry *-- JournalEntry : entry
    JournalEntry "1" *-- "2..*" JournalEntryLine : lines
    JournalEntry --> LedgerCurrency : currency
    JournalEntryLine ..> Account : by ID
    Account "0..1" <-- "0..*" Account : parent ID
    ChartOfAccounts o-- Account : account snapshot
    AccountingCalendar o-- AccountingPeriod : period snapshot
    PostedJournalEntry ..> AccountingPeriod : period ID
    PostedJournalEntry ..> PostedJournalEntry : reversalOf by ID
    LedgerBalance ..> JournalEntryLine : movements
```

The model uses immutable Java records for individual values and validated collections/snapshots for the aggregate model. Journal entry construction checks its intrinsic accounting rules even when invoked without Spring.

## 3. Application contracts and implementation class diagram

```mermaid
classDiagram
    direction TB
    class PostJournalEntryUseCase {
        <<interface>>
        +post(command) Result
    }
    class ReverseJournalEntryUseCase {
        <<interface>>
        +reverse(command) Result
    }
    class LedgerAdministrationUseCase {
        <<interface>>
        +accounts()
        +createAccount(command)
        +addMonthlyPeriods(year, status)
        +closePeriod(id)
    }
    class LedgerReportingUseCase {
        <<interface>>
        +trialBalance(range)
        +generalLedger(accountId, range)
        +journal(range)
    }
    class LedgerStore {
        <<interface>>
        +inTransaction(operation)
    }
    class Session {
        <<interface>>
        +currency()
        +chart()
        +calendar()
        +findByRequestId(id)
        +findByEntryId(id)
        +findReversalOf(id)
        +postings()
        +insert(posting)
        +replaceChart(chart)
        +replaceCalendar(calendar)
    }
    LedgerController --> PostJournalEntryUseCase
    LedgerController --> ReverseJournalEntryUseCase
    LedgerController --> LedgerAdministrationUseCase
    LedgerController --> LedgerReportingUseCase
    PostJournalEntryUseCase <|.. PostingService
    ReverseJournalEntryUseCase <|.. ReversalService
    LedgerAdministrationUseCase <|.. LedgerAdministrationService
    LedgerReportingUseCase <|.. LedgerReportingService
    PostingService --> LedgerStore
    ReversalService --> LedgerStore
    LedgerAdministrationService --> LedgerStore
    LedgerReportingService --> LedgerStore
    LedgerAdministrationService --> AccountCreationGuide
    LedgerStore --> Session : transactional scope
    LedgerStore <|.. JpaLedgerStore
    LedgerStore <|.. InMemoryLedgerStore
```

`Session` is nested in `LedgerStore`; the diagram abbreviates its name. A session belongs to one transaction and must not escape it. The JPA adapter reconstructs domain snapshots from entities; it does not expose persistence entities to the application core.

## 4. Posting validation flow

This shows the usual use-case path after the REST layer's structural validation and command construction. The idempotency check happens first inside the storage transaction to allow a successful historical request to be replayed after its period closes.

```mermaid
flowchart TD
    A["Receive valid posting command"] --> B["Begin transaction; select company schema and lock ledger"]
    B --> C{"Request ID exists?"}
    C -->|Yes| D{"Identical posting payload?"}
    D -->|Yes| R["Return original entry: HTTP 200"]
    D -->|No| X["Conflict: HTTP 409"]
    C -->|No| E{"Currency matches ledger?"}
    E -->|Yes| F{"Valid entry and line amounts?<br/>Debits equal credits?"}
    F -->|Yes| G{"Accounts exist and accept postings?"}
    G -->|Yes| H{"Posting date belongs to OPEN period?"}
    H -->|Yes| I["Insert header and all lines"]
    I --> J{"Transaction commits?"}
    J -->|Yes| K["Return new entry: HTTP 201"]
    J -->|No| Y["Rollback; return error"]
    E -->|No| Z["Reject: HTTP 400"]
    F -->|No| Z
    G -->|No| Z
    H -->|No| Z
    Z --> U["Rollback / no new posting"]
    X --> U
```

Database conflicts map to HTTP 409 when reported as a data-integrity violation. Other unexpected failures may return a server error. Successful insertion and commit must precede the new-entry response.

## 5. Posting sequence and transaction boundary

```mermaid
sequenceDiagram
    autonumber
    participant C as ERP client
    participant W as LedgerController
    participant S as PostingService
    participant P as JpaLedgerStore via LedgerStore
    participant D as PostgreSQL
    Note over C,W: Internal token and canonical company UUID headers validated
    C->>W: POST /journal (requestId + lines)
    W->>S: post(Command)
    S->>P: inTransaction(operation)
    P->>D: BEGIN; set transaction-local search_path; lock company settings row
    S->>P: session.findByRequestId()
    P->>D: Read by unique request ID
    alt Existing identical posting
        D-->>P: Existing posting
        P-->>S: Replayed result after transaction
        S-->>W: Result(replayed=true)
        W-->>C: 200 OK, original entry
    else New request
        S->>P: Read currency, chart, calendar
        P->>D: Retrieve persisted state
        Note over S: Domain validation: balance, amounts,<br/>accounts, period, currency
        S->>P: session.insert(posting)
        P->>D: Persist header and lines
        P->>D: COMMIT
        P-->>S: Result after successful commit
        S-->>W: Result(replayed=false)
        W-->>C: 201 Created
    else Conflict or invalid command
        Note over S,P: Throw validation/conflict exception
        P->>D: ROLLBACK
        W-->>C: 400 or 409
    end
```

The diagram simplifies callback execution within `TransactionTemplate`; the service's session operations actually execute inside the transaction established by the adapter.

## 6. Relational persistence / ER diagram

The relational structure is managed by [V1__ledger_schema.sql](../src/main/resources/db/migration/V1__ledger_schema.sql). The JPA entities map the same five tables inside each independently provisioned company schema. IDs and request IDs are scoped by schema, not globally unique across all companies.

```mermaid
erDiagram
    LEDGER_SETTINGS ||--o{ LEDGER_JOURNAL : "currency"
    LEDGER_ACCOUNT o|--o{ LEDGER_ACCOUNT : "parent"
    LEDGER_PERIOD ||--o{ LEDGER_JOURNAL : "contains"
    LEDGER_JOURNAL ||--o{ LEDGER_JOURNAL_LINE : "contains"
    LEDGER_ACCOUNT ||--o{ LEDGER_JOURNAL_LINE : "posted to"
    LEDGER_JOURNAL o|--o| LEDGER_JOURNAL : "reversal of"
    LEDGER_SETTINGS {
        int id PK
        varchar currency_code UK
    }
    LEDGER_ACCOUNT {
        varchar id PK
        varchar code UK
        varchar name
        varchar account_type
        varchar account_kind
        varchar parent_id FK
        boolean active
    }
    LEDGER_PERIOD {
        varchar id PK
        date start_date
        date end_date
        varchar status
    }
    LEDGER_JOURNAL {
        varchar id PK
        varchar request_id UK
        text source_module
        varchar period_id FK
        date posting_date
        text reference
        text description
        varchar currency_code FK
        varchar reversal_of FK, UK
    }
    LEDGER_JOURNAL_LINE {
        bigint id PK
        varchar entry_id FK
        int line_number
        varchar account_id FK
        numeric debit
        numeric credit
    }
```

The physical database allows zero or more lines during insertion; the application requires at least two in each committed posting. The database also has a unique composite key on (entry_id, line_number), non-overlapping period ranges, debit/credit check constraints and foreign-key constraints.

### Concurrency and atomicity

Every JPA adapter transaction selects the company schema using transaction-local PostgreSQL `search_path`, then takes a pessimistic write lock on that schema’s singleton `ledger_settings` row (READ COMMITTED isolation). Concurrent operations for the same company serialize across application instances, preventing competing account-code allocations, period-closure races, duplicate request IDs and simultaneous reversals. Separate company schemas have separate locks. Reports also use the same lock for a consistent snapshot. The database's unique and referential constraints provide additional protection.

The lock is a deliberate MVP trade-off: each company ledger has a serialization point, simple correctness versus limited throughput. It only protects writers that honor this adapter contract. External writes must not bypass the application. Full-entry balancing and other cross-row rules are primarily application/domain-enforced, not triggers in the database.

## 7. Deployment diagram

```mermaid
flowchart TB
    User["Local REST client"] -->|"127.0.0.1:8080"| App
    subgraph Host["Developer host / Docker Compose"]
        subgraph Network["Compose network"]
            App["app container<br/>Spring Boot + Java 21"]
            Pg["postgres container<br/>PostgreSQL 17"]
            App -->|"JDBC / postgres:5432"| Pg
        end
        Volume[("Named ledger-db volume")]
        Pg --> Volume
    end
```

The app uses environment configuration; Flyway provisions each company schema on the authenticated initialize endpoint; Hibernate automatic DDL is disabled. Provisioning initializes the tenant currency and chart once. Compose waits for the database health check before starting the application. The database is also published on host loopback port 5432 for local development. Public repository visibility does not make this API safe to deploy publicly.

## 8. Testing strategy

- **Core checks:** the same 120 framework-independent checks are run by `scripts/test-core.sh` and the JUnit dynamic-test wrappers.
- **In-memory adapter:** tests the application contracts, including atomicity, idempotency, period rules, reversals and reporting, without a database.
- **HTTP integration test:** `PostgresLedgerIntegrationTest` starts a disposable PostgreSQL Testcontainer, boots Spring, posts through HTTP and checks persistence/reporting, authentication, company isolation and journal date ranges. Requires Docker; skips when Docker is unavailable.

See the [README](../README.md#run-tests) for commands and verification status.

## 9. Company isolation and provisioning

```mermaid
sequenceDiagram
    participant E as Trusted ERP backend
    participant F as CompanyFilter
    participant C as Controller
    participant P as LedgerProvisioner
    participant S as JpaLedgerStore
    participant D as PostgreSQL
    E->>F: POST /initialize with service token and company UUID
    F->>F: Validate token and canonical UUID
    F->>C: Enter request-local company context
    C->>P: Initialize selected tenant
    P->>D: Flyway migrate ledger_<uuid without hyphens>
    P->>S: Initialize persisted currency and starter chart
    S->>D: SET LOCAL search_path; lock settings; seed once
    D-->>S: Commit
    S-->>C: Ready
    C-->>E: 200 + currency
    F->>F: Clear request-local context
```

The trusted backend decides which company an authenticated user may access. The ledger authenticates that backend's token, not the user. No implicit default company or public-schema fallback is available. PostgreSQL resets the transaction-local search path when the transaction completes. This is application-level isolation with one privileged database role, not database-level credential segregation; do not expose the service or database directly to untrusted clients.

See [the integration guide](integration.md) for deployment, compatibility and source-domain boundaries.
