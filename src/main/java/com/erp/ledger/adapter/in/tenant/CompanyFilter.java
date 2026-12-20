package com.erp.ledger.adapter.in.tenant;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.UUID;

/** Only a trusted, token-authenticated backend may choose the company scope. */
@Component
public class CompanyFilter extends OncePerRequestFilter {
    private final byte[] token;

    public CompanyFilter(@Value("${ledger.internal-token}") String token) {
        if (token == null || token.length() < 32) {
            throw new IllegalArgumentException("LEDGER_INTERNAL_TOKEN must contain at least 32 characters");
        }
        this.token = token.getBytes(StandardCharsets.UTF_8);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String supplied = request.getHeader("X-Ledger-Token");
        if (supplied == null || !MessageDigest.isEqual(token, supplied.getBytes(StandardCharsets.UTF_8))) {
            response.sendError(401, "Internal authentication required");
            return;
        }
        String rawCompany = request.getHeader("X-Ledger-Company");
        UUID company;
        try {
            if (rawCompany == null) throw new IllegalArgumentException();
            company = UUID.fromString(rawCompany);
            if (!company.toString().equals(rawCompany)) throw new IllegalArgumentException();
        } catch (IllegalArgumentException ex) {
            response.sendError(400, "Canonical company UUID required");
            return;
        }
        try (var scope = CompanyScope.enter(company)) {
            chain.doFilter(request, response);
        } catch (IOException | ServletException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ServletException(ex);
        }
    }
}
