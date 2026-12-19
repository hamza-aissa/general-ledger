# General Ledger

A small, framework-independent accounting core wrapped in a Spring Boot REST API and backed by PostgreSQL. This is a learning-oriented ERP General Ledger module built around **hexagonal architecture (ports and adapters)** and double-entry bookkeeping.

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
| Reporting | Date-range trial balance and detailed account ledger with running balances |
| Persistence | JPA adapter, atomic transactions, Flyway schema and PostgreSQL constraints |

## Architecture at a glance

```mermaid
flowchart LR
    Client["ERP modules / REST client"] --> Web["LedgerController<br/>Spring MVC"]
    subgraph Core["Framework-independent business core"]
        direction TB
        In["Inbound use-case interfaces"] --> App["Application services"]
        App --> Domain["Domain models & accounting rules"]
        App --> Out["LedgerStore<br/>outbound port"]
    end
    Web --> In
    Jpa["JpaLedgerStore<br/>Spring Data JPA"] -. implements .-> Out
    Memory["InMemoryLedgerStore<br/>test adapter"] -. implements .-> Out
    Jpa --> DB[("PostgreSQL")]
    Flyway["Flyway migrations"] --> DB
```

The arrows into the core represent dependencies/use of its interfaces. The application calls the outbound interface at runtime; the implementation is injected by Spring. Domain and application code do not depend on Spring, Hibernate or PostgreSQL.

## Documentation

- [Architecture & design](docs/architecture.md) — component, class, sequence, flowchart and persistence diagrams.
- [Accounting model & rules](docs/accounting.md) — business concepts, account hierarchy, allocation rules, posting, reversal, periods and reports.
- [REST API & walkthrough](docs/api.md) — endpoint reference, JSON payloads, status codes and a worked example.

## Quick start

### Docker Desktop / Docker Engine

Clone this repository and start the application and database together:

```bash
git clone https://github.com/hamza-aissa/general-ledger.git
cd general-ledger

export LEDGER_DB_PASSWORD='replace-with-a-local-development-password'
export LEDGER_CURRENCY=TND

docker compose up --build -d
docker compose logs -f app
```

The first build downloads Maven dependencies and may take a few minutes. The app binds to localhost on your host by default. Both containers are connected on the Compose network.

Once the app is ready:

```bash
curl http://127.0.0.1:8080/api/v1/ledger
```

Expected response for a new TND ledger:

```json
{"currency":"TND","fractionDigits":3}
```

Create open accounting periods before you post:

```bash
curl -X POST http://127.0.0.1:8080/api/v1/ledger/periods/monthly \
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
export LEDGER_DB_PASSWORD='replace-with-a-local-development-password'
export LEDGER_CURRENCY=TND
docker compose up -d postgres
mvn spring-boot:run
```

| Environment variable | Default / requirement |
| --- | --- |
| `LEDGER_DB_PASSWORD` | Required; do not commit secrets |
| `LEDGER_CURRENCY` | Required on startup (e.g. TND, EUR, USD) |
| `LEDGER_DB_URL` | `jdbc:postgresql://localhost:5432/ledger` (Compose app uses postgres host) |
| `LEDGER_DB_USER` | `ledger` |
| `LEDGER_BIND_ADDRESS` | `127.0.0.1` locally; Compose overrides inside container |
| `LEDGER_PORT` | `8080` locally |

A new database is seeded with the starter chart and chosen currency once. Later currency changes fail rather than silently converting history. There are intentionally no automatically opened periods.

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

**Verification status:** the 119 framework-independent checks have passed. The full Maven / Testcontainers run, PostgreSQL integration and application image build have not been independently verified in the restricted development workspace.

## Repository map

```text
src/main/java/com/erp/ledger/
  domain/model/              Pure Java accounting model and invariants
  application/
    port/in/                 Use-case contracts
    port/out/                Transactional storage contract
    service/                 Posting, reversal, reporting and administration
  adapter/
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

This is an initial single-company, single-currency GL backend for local learning and development, not a statutory accounting product or a production deployment.

- No authentication, authorization, multi-company isolation, currency conversion, year-end close, or statutory financial statements. Do not expose the API publicly.
- Account editing/deletion and reopening or resizing periods are not implemented.
- One pessimistic ledger-wide lock serializes all adapter operations for simple consistency (including reads). It is not a high-throughput design.
- Reports currently load posting snapshots and calculate in Java instead of using optimized SQL reporting or stored balance tables.
- The starter chart is a replaceable five-range convention, not a universally mandated chart or a jurisdiction-specific plan.
- Financial data and configuration secrets are not included in this repository.
- A software license has not been selected. Public visibility is not itself an open-source license.
