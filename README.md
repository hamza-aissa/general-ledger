# General Ledger

An independently deployable **multi-company general ledger service** for ERP and accounting applications. Its framework-independent double-entry accounting core is exposed through a Spring Boot REST API, backed by PostgreSQL and organized using **hexagonal architecture (ports and adapters)**.

Originally developed as a standalone accounting module and subsequently integrated into [Synclera](https://github.com/hamza-aissa/Synclera), the ledger remains independent of that application: any trusted backend can use the same REST contract.

[![Ledger checks](https://github.com/hamza-aissa/general-ledger/actions/workflows/ci.yml/badge.svg)](https://github.com/hamza-aissa/general-ledger/actions/workflows/ci.yml)

Java 21 · Spring Boot 4.1.3 · Spring Data JPA · PostgreSQL 17 · Flyway · Maven · Docker Compose

## What it does

The GL is the financial record of an ERP: purchasing, sales, payroll and other modules send accounting movements; the GL validates them, records them atomically and provides financial reports. It does not calculate the source module's business transaction (sales tax, payroll, stock valuation, etc.).

| Capability | Implementation |
| --- | --- |
| Double-entry accounting | Immutable journal entries; balanced debits and credits; exact decimal amounts |
| Chart of accounts | Hierarchical summary/posting accounts; 31 seeded example accounts |
| Guided account creation | Deterministic questionnaire, classification, parent selection and code allocation |
| Accounting periods | Monthly or custom periods, overlap prevention, explicit closing |
| Direct posting | No draft or approval state |
| Idempotency | Identical request-ID retries return the original posting; changed payloads conflict |
| Corrections | Full linked reversal; original posting is preserved |
| Currency | One configured ISO currency per ledger, exact minor-unit precision |
| Reporting | Date-range trial balance, detailed account ledger and immutable journal export |
| Multi-company | Explicit company UUID, shared internal service token and isolated PostgreSQL schemas |
| Persistence | JPA adapter, atomic transactions, Flyway schema and PostgreSQL constraints |

## Architecture at a glance

```mermaid
flowchart LR
    Client["Trusted ERP backend"] --> Auth["CompanyFilter<br/>service token + company UUID"]
    Auth --> Web["LedgerController<br/>Spring MVC"]
    subgraph Core["Framework-independent business core"]
        direction TB
        In["Inbound use-case interfaces"] --> App["Application services"]
        App --> Domain["Domain models & accounting rules"]
        App --> Out["LedgerStore<br/>outbound port"]
    end
    Web --> In
    Jpa["JpaLedgerStore<br/>Spring Data JPA"] -. implements .-> Out
    Memory["InMemoryLedgerStore<br/>test adapter"] -. implements .-> Out
    Jpa --> DB[("PostgreSQL<br/>schema per company")]
    Flyway["LedgerProvisioner + Flyway"] --> DB
```

The arrows into the core represent dependencies/use of its interfaces. The application calls the outbound interface at runtime; the implementation is injected by Spring. Domain and application code do not depend on Spring, Hibernate or PostgreSQL.

## Documentation

- [Architecture & design](docs/architecture.md) — component, class, sequence, flowchart and persistence diagrams.
- [Accounting model & rules](docs/accounting.md) — business concepts, account hierarchy, allocation rules, posting, reversal, periods and reports.
- [REST API & walkthrough](docs/api.md) — endpoint reference, JSON payloads, status codes and a worked example.
- [ERP integration guide](docs/integration.md) — ownership boundaries, security, provisioning, durable delivery, migration guidance and a complete accounting workflow.

## Quick start

### Docker Desktop / Docker Engine

Clone this repository and start the application and database together:

```bash
git clone https://github.com/hamza-aissa/general-ledger.git
cd general-ledger

export LEDGER_DB_PASSWORD="$(openssl rand -hex 24)"
export LEDGER_INTERNAL_TOKEN="$(openssl rand -hex 32)"
export LEDGER_CURRENCY=TND
export LEDGER_COMPANY_UUID="10000000-0000-4000-8000-000000000001"

docker compose up --build -d
docker compose logs -f app
```

The first build downloads Maven dependencies and may take a few minutes. The app binds to localhost on your host by default. Both containers are connected on the Compose network. Keep the token, database password and company UUID consistent when restarting the same development stack; store real credentials outside Git.

Once the app is ready, explicitly provision the selected company ledger (repeat safely with the same tenant UUID):

```bash
BASE=http://127.0.0.1:8080/api/v1/ledger
ledger_curl() {
  curl -fsS -H "X-Ledger-Token: $LEDGER_INTERNAL_TOKEN" \
    -H "X-Ledger-Company: $LEDGER_COMPANY_UUID" "$@"
}
ledger_curl -X POST "$BASE/initialize"
ledger_curl "$BASE"
```

Expected response for a new TND ledger:

```json
{"currency":"TND","fractionDigits":3}
```

Create open accounting periods before you post:

```bash
ledger_curl -X POST "$BASE/periods/monthly" \
  -H 'Content-Type: application/json' \
  -d '{"year":2026,"status":"OPEN"}'
```

Then follow the [worked example](docs/api.md#worked-example-fresh-ledger). The [requests.http](requests.http) file contains additional IDE-friendly requests.

Stop without deleting accounting history:

```bash
docker compose down
```

**Do not use `docker compose down -v` unless you intend to destroy the database.** The named volume survives ordinary restarts and shutdown.

### Local Java and Maven

Requires Java 21+, Maven and a running PostgreSQL database. To use the Compose database but run Spring Boot on your host:

```bash
export LEDGER_DB_PASSWORD="$(openssl rand -hex 24)"
export LEDGER_INTERNAL_TOKEN="$(openssl rand -hex 32)"
export LEDGER_CURRENCY=TND
export LEDGER_COMPANY_UUID="10000000-0000-4000-8000-000000000001"
docker compose up -d postgres
mvn spring-boot:run
```

| Environment variable | Default / requirement |
| --- | --- |
| `LEDGER_DB_PASSWORD` | Required; do not commit secrets |
| `LEDGER_INTERNAL_TOKEN` | Required, at least 32 characters; trusted backend only |
| `LEDGER_CURRENCY` | Defaults to TND; e.g. EUR or USD |
| `LEDGER_DB_URL` | `jdbc:postgresql://localhost:5432/ledger` (Compose app uses postgres host) |
| `LEDGER_DB_USER` | `ledger` |
| `LEDGER_BIND_ADDRESS` | `127.0.0.1` locally; Compose overrides inside container |
| `LEDGER_PORT` | `8080` locally |

Each company's explicit initialization runs Flyway against its own schema and seeds the starter chart and configured currency once. Later currency mismatches fail rather than silently converting history. There are intentionally no automatically opened periods.

**Upgrade from the initial single-ledger release:** existing data in the old `public` schema is not migrated automatically. Use a new database for experimentation and see the [migration notes](docs/integration.md#upgrade-from-the-initial-single-company-release) before upgrading an existing instance.

## Run tests

The core tests are independent of Spring, network access and Docker:

```bash
./scripts/test-core.sh
```

The full Maven suite runs the same core checks via JUnit and includes a Spring Boot HTTP / PostgreSQL integration test using Testcontainers:

```bash
mvn test
```

The integration test is skipped if Docker is unavailable. A skipped test is not an integration pass.

Without local Maven, compile and run the core Maven tests from a container:

```bash
docker run --rm -v "$PWD:/workspace" \
  -v ledger-maven-cache:/root/.m2 -w /workspace \
  maven:3.9-eclipse-temurin-21 \
  mvn test '-Dtest=*Test,!PostgresLedgerIntegrationTest'
```

For the full suite, prefer running Maven directly on a Docker-enabled host. On Docker Desktop for Mac, a Maven container can also access Docker using the host's socket (only mount this into trusted containers):

```bash
docker run --rm -v "$PWD:/workspace" \
  -v ledger-maven-cache:/root/.m2 \
  -v "$HOME/.docker/run/docker.sock:/var/run/docker.sock" \
  -e TESTCONTAINERS_HOST_OVERRIDE=host.docker.internal \
  -w /workspace maven:3.9-eclipse-temurin-21 mvn test
```

**Verification status:** the 120 framework-independent checks (including journal range/reversal coverage) have passed locally. The full Maven / Testcontainers run, PostgreSQL integration and application image build have not been independently verified in the restricted development workspace.

## Repository map

```text
src/main/java/com/erp/ledger/
  domain/model/              Pure Java accounting model and invariants
  application/
    port/in/                 Use-case contracts
    port/out/                Transactional storage contract
    service/                 Posting, reversal, reporting and administration
  adapter/
    in/tenant/               Token authentication and request company scope
    in/web/                  REST controller and exception mapping
    out/bootstrap/           Example chart & classification rules
    out/persistence/         In-memory and JPA adapters
  LedgerApplication.java     Spring Boot composition root
src/main/resources/
  application.yml            Environment-driven runtime configuration
  db/migration/              Versioned SQL schema
src/test/                    Core checks + JUnit and PostgreSQL HTTP integration
docs/                        Architecture, accounting and API guides
scripts/test-core.sh         Dependency-free test runner
requests.http                Example API requests
```

## Scope and limitations

This is an independently deployable multi-company ledger backend with one configured currency per company schema, not a certified statutory accounting product or a production-ready deployment.

- Trusted service-token authentication and company schema isolation are implemented; end-user authentication/authorization must be provided by the calling application. Direct public API exposure is not supported.
- No currency conversion, year-end close, source-domain approval workflows, tax calculation, invoice allocation, or statutory financial statements. Integrators own these concerns.
- Account editing/deletion and reopening or resizing periods are not implemented.
- One pessimistic settings-row lock per company serializes its adapter operations for simple consistency (including reads). It is not a high-throughput design.
- Reports currently load posting snapshots and calculate in Java instead of using optimized SQL reporting or stored balance tables.
- The starter chart is a replaceable five-range convention, not a universally mandated chart or a jurisdiction-specific plan.
- Financial data and configuration secrets are not included in this repository.
- A software license has not been selected. Public visibility is not itself an open-source license.
