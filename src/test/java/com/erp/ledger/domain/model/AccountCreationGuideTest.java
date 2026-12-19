package com.erp.ledger.domain.model;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import java.util.stream.Stream;

class AccountCreationGuideTest {
    @TestFactory
    Stream<DynamicTest> creationRules() {
        return AccountCreationGuideChecks.cases().stream()
                .map(check -> DynamicTest.dynamicTest(check.name(), check.test()::run));
    }
}
