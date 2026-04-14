package com.reconciliation.engine.reconciliation;

import com.opencsv.CSVReader;
import com.opencsv.exceptions.CsvValidationException;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.Reader;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Parses bank statement CSVs into {@link ExternalStatement}s.
 *
 * <p>Expected header (case-insensitive, any column order):
 * {@code bank_code,account_ref,external_ref,amount,currency,description,posted_at}
 *
 * <p>{@code amount} is signed: positive for credits, negative for debits.
 * {@code posted_at} accepts ISO date (yyyy-MM-dd) or ISO datetime.
 */
@Component
public class CsvStatementParser {

    private static final List<String> REQUIRED_COLUMNS = List.of(
            "bank_code", "account_ref", "external_ref", "amount", "currency", "posted_at"
    );

    public List<ExternalStatement> parse(Reader csvReader) throws IOException {
        try (CSVReader reader = new CSVReader(csvReader)) {
            String[] header = reader.readNext();
            if (header == null) {
                throw new IllegalArgumentException("CSV is empty");
            }
            Map<String, Integer> columnIndex = new HashMap<>();
            for (int i = 0; i < header.length; i++) {
                columnIndex.put(header[i].trim().toLowerCase(), i);
            }
            for (String required : REQUIRED_COLUMNS) {
                if (!columnIndex.containsKey(required)) {
                    throw new IllegalArgumentException("Missing required column: " + required);
                }
            }

            List<ExternalStatement> rows = new ArrayList<>();
            String[] line;
            int lineNumber = 1;
            while ((line = reader.readNext()) != null) {
                lineNumber++;
                try {
                    rows.add(rowToStatement(line, columnIndex));
                } catch (RuntimeException e) {
                    throw new IllegalArgumentException(
                            "Failed to parse CSV line " + lineNumber + ": " + e.getMessage(), e);
                }
            }
            return rows;
        } catch (CsvValidationException e) {
            throw new IOException("CSV validation failed", e);
        }
    }

    private ExternalStatement rowToStatement(String[] row, Map<String, Integer> idx) {
        return new ExternalStatement(
                UUID.randomUUID(),
                col(row, idx, "bank_code"),
                col(row, idx, "account_ref"),
                col(row, idx, "external_ref"),
                new BigDecimal(col(row, idx, "amount")),
                col(row, idx, "currency"),
                idx.containsKey("description") ? col(row, idx, "description") : null,
                parseInstant(col(row, idx, "posted_at")),
                false,
                null
        );
    }

    private String col(String[] row, Map<String, Integer> idx, String name) {
        Integer i = idx.get(name);
        if (i == null || i >= row.length) return null;
        String value = row[i];
        return value == null ? null : value.trim();
    }

    private Instant parseInstant(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("posted_at is required");
        }
        // Try ISO datetime first, then date-only
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException ignored) { /* try next */ }
        try {
            return LocalDateTime.parse(value).toInstant(ZoneOffset.UTC);
        } catch (DateTimeParseException ignored) { /* try next */ }
        try {
            return LocalDate.parse(value, DateTimeFormatter.ISO_LOCAL_DATE)
                    .atStartOfDay(ZoneOffset.UTC).toInstant();
        } catch (DateTimeParseException e) {
            throw new IllegalArgumentException("Invalid posted_at: " + value);
        }
    }
}
