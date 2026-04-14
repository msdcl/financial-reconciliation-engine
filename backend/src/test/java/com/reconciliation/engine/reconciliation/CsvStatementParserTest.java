package com.reconciliation.engine.reconciliation;

import org.junit.jupiter.api.Test;

import java.io.StringReader;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CsvStatementParserTest {

    private final CsvStatementParser parser = new CsvStatementParser();

    @Test
    void parsesValidCsv() throws Exception {
        String csv = """
                bank_code,account_ref,external_ref,amount,currency,description,posted_at
                CHASE,acc-001,ref-1,100.50,USD,Coffee shop,2026-04-10
                CHASE,acc-001,ref-2,-50.25,USD,Refund,2026-04-11T08:30:00Z
                """;

        List<ExternalStatement> statements = parser.parse(new StringReader(csv));

        assertThat(statements).hasSize(2);
        assertThat(statements.get(0).bankCode()).isEqualTo("CHASE");
        assertThat(statements.get(0).amount()).isEqualByComparingTo("100.50");
        assertThat(statements.get(0).postedAt()).isEqualTo(Instant.parse("2026-04-10T00:00:00Z"));
        assertThat(statements.get(1).amount()).isEqualByComparingTo("-50.25");
    }

    @Test
    void rejectsCsvMissingRequiredColumns() {
        String csv = """
                bank_code,account_ref,amount,currency
                CHASE,acc-001,100.50,USD
                """;

        assertThatThrownBy(() -> parser.parse(new StringReader(csv)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Missing required column");
    }

    @Test
    void allowsHeaderInDifferentOrder() throws Exception {
        String csv = """
                amount,currency,bank_code,external_ref,account_ref,posted_at
                75.00,USD,WELLS,ref-99,acc-9,2026-04-10
                """;

        List<ExternalStatement> statements = parser.parse(new StringReader(csv));

        assertThat(statements).hasSize(1);
        assertThat(statements.get(0).bankCode()).isEqualTo("WELLS");
        assertThat(statements.get(0).accountRef()).isEqualTo("acc-9");
        assertThat(statements.get(0).amount()).isEqualByComparingTo("75.00");
    }

    @Test
    void surfacesParseErrorWithLineNumber() {
        String csv = """
                bank_code,account_ref,external_ref,amount,currency,posted_at
                CHASE,acc-1,ref-1,not-a-number,USD,2026-04-10
                """;

        assertThatThrownBy(() -> parser.parse(new StringReader(csv)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("line 2");
    }
}
