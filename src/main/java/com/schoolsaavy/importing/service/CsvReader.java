package com.schoolsaavy.importing.service;

import com.schoolsaavy.common.exception.ApiExceptions;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Reads a student-import CSV into header-keyed rows.
 *
 * <p>Hand-rolled rather than pulled from a library because the requirement is
 * narrow — RFC 4180 quoting, a header row, no streaming API needed — and the
 * quoting rules are short enough to state and test outright.
 *
 * <h2>What it handles</h2>
 * <ul>
 *   <li>Quoted fields containing commas, newlines and escaped quotes
 *       ({@code ""}).</li>
 *   <li>A UTF-8 byte-order mark, which Excel writes and which would otherwise
 *       become part of the first header name — turning {@code admission_number}
 *       into something that matches nothing.</li>
 *   <li>Both {@code \r\n} and {@code \n} line endings.</li>
 *   <li>Rows with fewer cells than headers: the missing ones read as absent
 *       rather than throwing, so the row is reported with proper field errors.</li>
 * </ul>
 */
public final class CsvReader {

    /** The UTF-8 BOM, as a char. Excel prefixes exported CSVs with it. */
    private static final char BOM = '﻿';

    private CsvReader() {
    }

    /** A parsed file: its headers, and one map per data row. */
    public record Parsed(List<String> headers, List<Map<String, String>> rows) {

        public boolean isEmpty() {
            return rows.isEmpty();
        }
    }

    /**
     * Reads the whole file.
     *
     * @param maxRows refuse files longer than this, so one upload cannot occupy a
     *                request thread indefinitely
     */
    public static Parsed read(InputStream input, int maxRows) {
        List<List<String>> records = new ArrayList<>();

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(input, StandardCharsets.UTF_8))) {

            List<String> current = new ArrayList<>();
            StringBuilder field = new StringBuilder();
            boolean inQuotes = false;
            boolean fieldWasQuoted = false;
            boolean atStart = true;

            int character;
            while ((character = reader.read()) != -1) {
                char c = (char) character;

                if (atStart) {
                    atStart = false;
                    if (c == BOM) {
                        continue;   // Excel's byte-order mark
                    }
                }

                if (inQuotes) {
                    if (c == '"') {
                        // A doubled quote inside a quoted field is a literal quote.
                        reader.mark(1);
                        int next = reader.read();
                        if (next == '"') {
                            field.append('"');
                        } else {
                            inQuotes = false;
                            if (next != -1) {
                                reader.reset();
                            }
                        }
                    } else {
                        field.append(c);
                    }
                    continue;
                }

                switch (c) {
                    case '"' -> {
                        inQuotes = true;
                        fieldWasQuoted = true;
                    }
                    case ',' -> {
                        current.add(finish(field, fieldWasQuoted));
                        field.setLength(0);
                        fieldWasQuoted = false;
                    }
                    case '\r' -> {
                        // Swallow; the \n that follows ends the record.
                    }
                    case '\n' -> {
                        current.add(finish(field, fieldWasQuoted));
                        field.setLength(0);
                        fieldWasQuoted = false;

                        if (!isBlankRecord(current)) {
                            records.add(new ArrayList<>(current));
                            if (records.size() > maxRows + 1) {   // +1 for the header
                                throw new ApiExceptions.BusinessRule(
                                        "The file has more than " + maxRows + " rows. "
                                                + "Please split it and upload in parts.");
                            }
                        }
                        current.clear();
                    }
                    default -> field.append(c);
                }
            }

            // The last line may not end with a newline.
            current.add(finish(field, fieldWasQuoted));
            if (!isBlankRecord(current)) {
                records.add(current);
            }

        } catch (IOException e) {
            throw new ApiExceptions.BusinessRule("The file could not be read: " + e.getMessage());
        }

        if (records.isEmpty()) {
            throw new ApiExceptions.BusinessRule("The file is empty.");
        }

        return toParsed(records);
    }

    /**
     * Turns records into header-keyed rows.
     *
     * <p>Header names are lower-cased and trimmed, so {@code Admission_Number}
     * and {@code  admission_number } both work — the file is produced by hand or
     * by Excel, and neither is careful about that.
     */
    private static Parsed toParsed(List<List<String>> records) {
        List<String> headers = new ArrayList<>();
        for (String raw : records.get(0)) {
            headers.add(raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT));
        }

        List<String> missing = StudentImportRow.REQUIRED_HEADERS.stream()
                .filter(required -> !headers.contains(required))
                .toList();

        if (!missing.isEmpty()) {
            throw new ApiExceptions.BusinessRule(
                    "Missing required columns: " + String.join(", ", missing));
        }

        List<Map<String, String>> rows = new ArrayList<>(records.size() - 1);
        for (int i = 1; i < records.size(); i++) {
            List<String> cells = records.get(i);
            Map<String, String> row = new LinkedHashMap<>();

            for (int column = 0; column < headers.size(); column++) {
                // A short row leaves later columns absent rather than throwing;
                // the row validator reports them as missing fields.
                row.put(headers.get(column), column < cells.size() ? cells.get(column) : null);
            }
            rows.add(row);
        }

        return new Parsed(List.copyOf(headers), List.copyOf(rows));
    }

    /**
     * Finishes a field.
     *
     * <p>Unquoted fields are trimmed; quoted ones are not, because the quotes were
     * the author saying the whitespace matters.
     */
    private static String finish(StringBuilder field, boolean wasQuoted) {
        String value = field.toString();
        return wasQuoted ? value : value.trim();
    }

    /** A record of nothing but empty cells — a blank line in the file. */
    private static boolean isBlankRecord(List<String> record) {
        return record.stream().allMatch(cell -> cell == null || cell.isBlank());
    }
}
