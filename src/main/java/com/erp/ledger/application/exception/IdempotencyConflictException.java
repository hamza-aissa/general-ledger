package com.erp.ledger.application.exception;

/** One request id cannot represent two different financial operations. */
public final class IdempotencyConflictException extends IllegalArgumentException {
    public IdempotencyConflictException(String requestId) {
        super("Request id was already used with different posting data: " + requestId);
    }
}
