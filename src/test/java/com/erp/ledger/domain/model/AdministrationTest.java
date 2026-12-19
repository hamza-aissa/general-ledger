package com.erp.ledger.domain.model;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;
import java.util.stream.Stream;

class AdministrationTest {
    @TestFactory
    Stream<DynamicTest> administration() {
        return AdministrationChecks.cases().stream()
                .map(check -> DynamicTest.dynamicTest(check.name(), check.test()::run));
    }
}
