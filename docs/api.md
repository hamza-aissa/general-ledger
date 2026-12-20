# REST API and worked example

[Back to README](../README.md) · [Architecture](architecture.md) · [Accounting model](accounting.md)

Base URL: `http://127.0.0.1:8080/api/v1/ledger`

The API uses standard Spring MVC and JSON. Dates are ISO `YYYY-MM-DD`. Currency uses an ISO currency code. Amounts are decimal numbers, not floating-point values in the Java domain. Endpoints refer to technical account IDs, not necessarily account codes.

This private API requires **both** headers on every request:

| Header | Requirement |
| --- | --- |
| `X-Ledger-Token` | Configured internal service token (minimum 32 characters) |
| `X-Ledger-Company` | Canonical lowercase UUID of the target company |

A trusted ERP backend authenticates its end users, checks their access to the company and supplies these headers. The ledger does not independently enforce end-user permissions. Do not place the service token in a frontend or expose this API publicly.

## Endpoint reference

| Method | Path relative to base | Description | Success |
| --- | --- | --- | --- |
| POST | `/initialize` | Idempotent company schema provisioning and starter chart | 200 |
| GET | `/` | Currency and precision | 200 |
| GET | `/accounts` | Chart snapshot | 200 |
| GET | `/accounts/questions` | First account wizard question | 200 |
| GET | `/accounts/questions/{nature}` | Follow-up question, if needed | 200 / 204 |
| POST | `/accounts` | Guided account creation | 201 |
| GET | `/periods` | Accounting calendar | 200 |
| POST | `/periods` | Create a custom period | 201 |
| POST | `/periods/monthly` | Create twelve monthly periods | 201 |
| POST | `/periods/{id}/close` | Close an accounting period | 200 |
| POST | `/journal` | Direct posting | 201 / 200 on replay |
| GET | `/journal/{id}` | Retrieve one immutable posting | 200 / 404 |
| POST | `/journal/{id}/reverse` | Full reversal | 201 / 200 on replay |
| GET | `/reports/journal?from=DATE&to=DATE` | Posted journal entries and original lines (bounded date window) | 200 |
| GET | `/reports/trial-balance?from=DATE&to=DATE` | Date-range trial balance | 200 |
| GET | `/reports/general-ledger/{accountId}?from=DATE&to=DATE` | Detailed account ledger | 200 |

Errors: 401 for missing/incorrect internal token, 400 for invalid company UUID, invalid request or business validation, 409 for uninitialized company, changed-payload request-ID reuse or database constraint conflict, 404 for a missing journal entry on the explicit lookup endpoint within the selected company. Other unexpected errors may produce 5xx. Business validation and database conflict responses use Spring's ProblemDetail format.

## Worked example (fresh ledger)

The following examples assume a newly initialized TND ledger, with the starter chart and no open periods or journal entries. They are illustrative and should not be run blindly against an existing accounting database. Reuse the exact request ID only when retrying the same posting.

Set the base URL and use the token already configured when starting the service. Choose a fresh demonstration company UUID or reuse the one from the README:

```bash
BASE=http://127.0.0.1:8080/api/v1/ledger
export LEDGER_COMPANY_UUID="10000000-0000-4000-8000-000000000001"
# LEDGER_INTERNAL_TOKEN must match the running application.
ledger_curl() {
  curl -fsS -H "X-Ledger-Token: $LEDGER_INTERNAL_TOKEN" \
    -H "X-Ledger-Company: $LEDGER_COMPANY_UUID" "$@"
}
ledger_curl -X POST "$BASE/initialize"
```

### 1. Inspect currency and accounts

```bash
ledger_curl "$BASE"
ledger_curl "$BASE/accounts"
ledger_curl "$BASE/periods"
```

Seed account IDs match their codes, so bank ID is `1120`, capital is `3100`, and equipment is `1510`.

### 2. Open accounting periods

```bash
ledger_curl -X POST "$BASE/periods/monthly" \
  -H 'Content-Type: application/json' \
  -d '{"year":2026,"status":"OPEN"}'
```

Run this only once for that year; overlapping existing periods are rejected. Alternatively, create a single custom period with the following body at `POST /periods` (do not create an overlapping monthly calendar as well):

```json
{"id":"2026-december-custom","startDate":"2026-12-01","endDate":"2026-12-31","status":"OPEN"}
```

### 3. Record initial capital

```bash
ledger_curl -X POST "$BASE/journal" \
  -H 'Content-Type: application/json' \
  -d '{
    "requestId":"demo-capital-001",
    "sourceModule":"ACCOUNTING",
    "reference":"CAP-001",
    "description":"Initial capital deposit",
    "postingDate":"2026-12-01",
    "currency":"TND",
    "lines":[
      {"accountId":"1120","debit":5000,"credit":0},
      {"accountId":"3100","debit":0,"credit":5000}
    ]
  }'
```

### 4. Record a computer purchase

```bash
ledger_curl -X POST "$BASE/journal" \
  -H 'Content-Type: application/json' \
  -d '{
    "requestId":"demo-purchase-001",
    "sourceModule":"PURCHASING",
    "reference":"INV-001",
    "description":"Computer purchase",
    "postingDate":"2026-12-19",
    "currency":"TND",
    "lines":[
      {"accountId":"1510","debit":1000,"credit":0},
      {"accountId":"1120","debit":0,"credit":1000}
    ]
  }'
```

Expected result: 201 Created. Example response (the real entry ID is generated by the server):

```json
{
  "entryId": "<generated UUID>",
  "requestId": "demo-purchase-001",
  "sourceModule": "PURCHASING",
  "periodId": "2026-12",
  "postingDate": "2026-12-19",
  "reference": "INV-001",
  "description": "Computer purchase",
  "currency": "TND",
  "reversalOf": null,
  "replayed": false,
  "lines": [
    {"accountId":"1510","debit":1000.000,"credit":0.000},
    {"accountId":"1120","debit":0.000,"credit":1000.000}
  ],
  "totalDebit": 1000.000,
  "totalCredit": 1000.000
}
```

Repeat the identical purchase request to receive HTTP 200 and `replayed: true`, with the same `entryId`. Change the amount for both lines but keep the same request ID to receive HTTP 409. Supply an unbalanced new posting to receive HTTP 400. Use a new ID for each legitimately new transaction.

To fetch the original posting, replace the placeholder with its actual ID:

```bash
ledger_curl "$BASE/journal/ENTRY_ID"
```

### 5. Inspect reports

```bash
ledger_curl "$BASE/reports/journal?from=2026-12-01&to=2026-12-31"
ledger_curl "$BASE/reports/trial-balance?from=2026-12-01&to=2026-12-31"
ledger_curl "$BASE/reports/general-ledger/1120?from=2026-12-01&to=2026-12-31"
```

For the two example entries before reversal, the nonzero posting rows of the trial balance are:

| Account | Opening | Period debits | Period credits | Closing signed balance |
| --- | ---: | ---: | ---: | ---: |
| 1120 Bank | 0 | 5,000 | 1,000 | 4,000 |
| 1510 Equipment | 0 | 1,000 | 0 | 1,000 |
| 3100 Capital | 0 | 0 | 5,000 | -5,000 |
| Total movement | 0 | 6,000 | 6,000 | 0 |

The journal-range endpoint returns an array of posting receipts with original lines, source references, request IDs, currency and reversal links, sorted by posting date then entry ID. The inclusive interval is bounded: at most 366 days between dates.

The trial balance returns account rows (including summary rollups and zero-balance accounts), totals and a `balanced` flag. The bank ledger returns its balance and movements, where the running balance becomes 5,000 after capital and 4,000 after purchase.

### 6. Create a guided account

Read the available questions:

```bash
ledger_curl "$BASE/accounts/questions"
ledger_curl "$BASE/accounts/questions/SPENT_COST"
```

Create an internet expense account:

```bash
ledger_curl -X POST "$BASE/accounts" \
  -H 'Content-Type: application/json' \
  -d '{"name":"Internet expenses","nature":"SPENT_COST","detail":"OPERATING_COST"}'
```

On the unchanged starter chart the next free code is 5260, parent 5200, type EXPENSE, kind POSTING. The server generates a new technical ID; use that ID for subsequent postings. If another account already occupies the code, the next available code is allocated. For owners’ interest or earned income (the enum values are `OWNERS_INTEREST` and `EARNED_INCOME`), use `detail: "NONE"` or omit detail.

### 7. Reverse an incorrect purchase

Replace ENTRY_ID with the actual generated ID returned in step 4:

```bash
ledger_curl -X POST "$BASE/journal/ENTRY_ID/reverse" \
  -H 'Content-Type: application/json' \
  -d '{
    "requestId":"demo-reverse-purchase-001",
    "sourceModule":"ACCOUNTING",
    "postingDate":"2026-12-19",
    "reason":"Incorrect purchase amount"
  }'
```

Do not provide amounts: the server swaps the original debits and credits, preserves its currency and reference, and creates a new linked entry. The bank's signed balance returns to 5,000 and equipment to zero. An identical retry returns the existing reversal. A second independent reversal of the same original is rejected. A corrected purchase can be submitted as a separate normal posting with a new request ID.

### 8. Close December

Only after completing the planned transactions:

```bash
ledger_curl -X POST "$BASE/periods/2026-12/close"
```

This blocks new December postings. Historical reporting and identical retries still work. The MVP does not expose reopening.

## Source of truth

Request/response DTOs and routes: [LedgerController.java](../src/main/java/com/erp/ledger/adapter/in/web/LedgerController.java). Error mapping: [LedgerExceptionHandler.java](../src/main/java/com/erp/ledger/adapter/in/web/LedgerExceptionHandler.java). IDE-friendly examples: [requests.http](../requests.http).
