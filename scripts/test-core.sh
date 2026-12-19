#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
if [[ -n "${JAVA_HOME:-}" ]]; then
  javac="$JAVA_HOME/bin/javac"
  java="$JAVA_HOME/bin/java"
else
  javac=javac
  java=java
fi
build_dir="$(mktemp -d)"
trap 'rm -rf "$build_dir"' EXIT
src_list="$build_dir/sources"
find src/main/java/com/erp/ledger/domain src/main/java/com/erp/ledger/application src/main/java/com/erp/ledger/adapter/out/bootstrap -name '*.java' | sort > "$src_list"
printf '%s\n' src/main/java/com/erp/ledger/adapter/out/persistence/InMemoryLedgerStore.java >> "$src_list"
find src/test/java -name '*Checks.java' | sort >> "$src_list"
"$javac" --release 21 -d "$build_dir" @"$src_list"
for check in JournalEntryChecks ChartOfAccountsChecks AccountingCalendarChecks AccountCreationGuideChecks PostingChecks ReversalChecks CurrencyChecks ReportingChecks AdministrationChecks; do
  "$java" -cp "$build_dir" "com.erp.ledger.domain.model.$check"
done
