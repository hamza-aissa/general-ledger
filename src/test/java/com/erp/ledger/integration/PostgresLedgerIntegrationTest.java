package com.erp.ledger.integration;

import com.erp.ledger.application.port.in.LedgerAdministrationUseCase;
import com.erp.ledger.application.port.out.LedgerStore;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

/** Actual PostgreSQL + Flyway + Hibernate + REST; skipped when Docker is unavailable. */
@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class PostgresLedgerIntegrationTest {
    @Container
    static final PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("ledger.currency", () -> "TND");
    }

    @LocalServerPort int port;
    @Autowired LedgerStore store;
    @Autowired LedgerAdministrationUseCase admin;
    private final HttpClient client = HttpClient.newHttpClient();

    @Test
    void fullLedgerWorkflowThroughHttpAndPostgres() throws Exception {
        assertEquals("TND", admin.currency().code());
        assertEquals(31, admin.accounts().size());

        assertEquals(201, request("POST", "/periods/monthly", """
                {"year":2026,"status":"OPEN"}
                """).statusCode());

        var newAccount = request("POST", "/accounts", """
                {"name":"Internet expenses","nature":"SPENT_COST","detail":"OPERATING_COST"}
                """);
        assertEquals(201, newAccount.statusCode(), newAccount.body());
        var account = admin.accounts().stream().filter(a -> a.code().equals("5260")).findFirst().orElseThrow();
        assertEquals("5200", account.parentId());

        String payload = """
                {"requestId":"operation-1","sourceModule":"purchase","reference":"INV-1",
                 "description":"Internet expense","postingDate":"2026-12-19","currency":"TND",
                 "lines":[{"accountId":"%s","debit":125.375,"credit":0},
                          {"accountId":"1120","debit":0,"credit":125.375}]}
                """.formatted(account.id());

        var posted = request("POST", "/journal", payload);
        assertEquals(201, posted.statusCode(), posted.body());
        var first = store.inTransaction(s -> s.findByRequestId("operation-1").orElseThrow());
        assertEquals(new BigDecimal("125.375"), first.entry().totalDebit());

        var retry = request("POST", "/journal", payload);
        assertEquals(200, retry.statusCode(), retry.body());
        assertTrue(retry.body().contains("\"replayed\":true"));
        assertEquals(1, store.inTransaction(s -> s.postings().size()).intValue());

        var conflict = request("POST", "/journal", payload.replace("125.375", "125.500"));
        assertEquals(409, conflict.statusCode(), conflict.body());

        var report = request("GET", "/reports/trial-balance?from=2026-12-01&to=2026-12-31", null);
        assertEquals(200, report.statusCode(), report.body());
        assertTrue(report.body().contains("\"balanced\":true"));
        assertTrue(report.body().contains("125.375"));

        var reversed = request("POST", "/journal/" + first.entry().id() + "/reverse", """
                {"requestId":"reverse-1","sourceModule":"manual","postingDate":"2026-12-19","reason":"Incorrect amount"}
                """);
        assertEquals(201, reversed.statusCode(), reversed.body());
        assertEquals(2, store.inTransaction(s -> s.postings().size()).intValue());
        assertEquals(first.entry().id(), store.inTransaction(s -> s.findByRequestId("reverse-1").orElseThrow().reversalOf()));

        var generalLedger = request("GET", "/reports/general-ledger/" + account.id() + "?from=2026-12-01&to=2026-12-31", null);
        assertEquals(200, generalLedger.statusCode(), generalLedger.body());
        assertTrue(generalLedger.body().contains("\"closingBalance\":0.000"));

        assertEquals(200, request("POST", "/periods/2026-12/close", null).statusCode());
        assertEquals(400, request("POST", "/journal", payload.replace("operation-1", "operation-2")).statusCode());
        assertEquals(200, request("POST", "/journal", payload).statusCode());
        assertEquals(2, store.inTransaction(s -> s.postings().size()).intValue());
    }

    private HttpResponse<String> request(String method, String path, String body) throws Exception {
        var builder = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/api/v1/ledger" + path));
        if (body == null) builder.method(method, HttpRequest.BodyPublishers.noBody());
        else builder.header("Content-Type", "application/json").method(method, HttpRequest.BodyPublishers.ofString(body));
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
    }
}
