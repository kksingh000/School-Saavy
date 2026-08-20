package com.schoolsaavy.importing.service;

import com.schoolsaavy.common.exception.ApiExceptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pins CSV parsing.
 *
 * <p>The input is a file a school administrator produced, most likely from Excel.
 * The awkward cases — byte-order marks, quoted commas, ragged rows, blank lines —
 * are the normal ones, and getting any of them wrong silently mis-imports children.
 */
class CsvReaderTest {

    private static final int MAX_ROWS = 1000;

    private static CsvReader.Parsed read(String csv) {
        return CsvReader.read(
                new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8)), MAX_ROWS);
    }

    /** A header line carrying the five required columns. */
    private static final String HEADER =
            "admission_number,first_name,last_name,date_of_birth,gender\n";

    @Nested
    @DisplayName("Basic reading")
    class Basics {

        @Test
        @DisplayName("headers and a row are read")
        void headerAndRow() {
            var parsed = read(HEADER + "2026/001,Asha,Verma,2015-04-03,female\n");

            assertThat(parsed.headers()).containsExactly(
                    "admission_number", "first_name", "last_name", "date_of_birth", "gender");
            assertThat(parsed.rows()).hasSize(1);
            assertThat(parsed.rows().get(0).get("first_name")).isEqualTo("Asha");
        }

        @Test
        @DisplayName("a file with no trailing newline still yields its last row")
        void noTrailingNewline() {
            var parsed = read(HEADER + "2026/001,Asha,Verma,2015-04-03,female");

            assertThat(parsed.rows()).hasSize(1);
        }

        @Test
        @DisplayName("CRLF line endings are handled")
        void windowsLineEndings() {
            var parsed = read(
                    "admission_number,first_name,last_name,date_of_birth,gender\r\n"
                            + "2026/001,Asha,Verma,2015-04-03,female\r\n");

            assertThat(parsed.rows()).hasSize(1);
            assertThat(parsed.rows().get(0).get("gender"))
                    .as("a stray \\r would make this 'female\\r' and fail validation")
                    .isEqualTo("female");
        }

        @Test
        @DisplayName("blank lines are skipped")
        void blankLines() {
            var parsed = read(HEADER
                    + "2026/001,Asha,Verma,2015-04-03,female\n"
                    + "\n"
                    + ",,,,\n"
                    + "2026/002,Ravi,Kumar,2015-06-11,male\n");

            assertThat(parsed.rows()).hasSize(2);
        }

        @Test
        @DisplayName("header names are lower-cased and trimmed")
        void normalisesHeaders() {
            var parsed = read(
                    " Admission_Number , First_Name ,last_name,DATE_OF_BIRTH,Gender\n"
                            + "2026/001,Asha,Verma,2015-04-03,female\n");

            assertThat(parsed.headers()).contains("admission_number", "first_name", "gender");
        }

        @Test
        @DisplayName("Excel's byte-order mark does not corrupt the first header")
        void stripsByteOrderMark() {
            var parsed = read("﻿" + HEADER + "2026/001,Asha,Verma,2015-04-03,female\n");

            // Without stripping, the first header is "﻿admission_number",
            // which matches nothing and fails the required-column check.
            assertThat(parsed.headers().get(0)).isEqualTo("admission_number");
            assertThat(parsed.rows().get(0).get("admission_number")).isEqualTo("2026/001");
        }
    }

    @Nested
    @DisplayName("Quoting")
    class Quoting {

        @Test
        @DisplayName("a quoted field may contain commas")
        void quotedComma() {
            var parsed = read(
                    "admission_number,first_name,last_name,date_of_birth,gender,address\n"
                            + "2026/001,Asha,Verma,2015-04-03,female,\"12 Main St, Springfield\"\n");

            assertThat(parsed.rows().get(0).get("address")).isEqualTo("12 Main St, Springfield");
        }

        @Test
        @DisplayName("a doubled quote inside a quoted field is one literal quote")
        void escapedQuote() {
            var parsed = read(
                    "admission_number,first_name,last_name,date_of_birth,gender\n"
                            + "2026/001,\"As\"\"ha\",Verma,2015-04-03,female\n");

            assertThat(parsed.rows().get(0).get("first_name")).isEqualTo("As\"ha");
        }

        @Test
        @DisplayName("a quoted field may span lines")
        void quotedNewline() {
            var parsed = read(
                    "admission_number,first_name,last_name,date_of_birth,gender,address\n"
                            + "2026/001,Asha,Verma,2015-04-03,female,\"Line one\nLine two\"\n");

            assertThat(parsed.rows()).hasSize(1);
            assertThat(parsed.rows().get(0).get("address")).isEqualTo("Line one\nLine two");
        }

        @Test
        @DisplayName("unquoted fields are trimmed, quoted ones are not")
        void trimming() {
            var parsed = read(
                    "admission_number,first_name,last_name,date_of_birth,gender\n"
                            + "  2026/001  ,\"  Asha  \",Verma,2015-04-03,female\n");

            assertThat(parsed.rows().get(0).get("admission_number")).isEqualTo("2026/001");
            assertThat(parsed.rows().get(0).get("first_name"))
                    .as("the quotes were the author saying the spaces matter")
                    .isEqualTo("  Asha  ");
        }
    }

    @Nested
    @DisplayName("Ragged and malformed input")
    class Ragged {

        @Test
        @DisplayName("a row with fewer cells than headers leaves the rest absent")
        void shortRow() {
            var parsed = read(HEADER + "2026/001,Asha\n");

            // Reported as missing fields by the row validator, not a parse crash.
            assertThat(parsed.rows().get(0).get("first_name")).isEqualTo("Asha");
            assertThat(parsed.rows().get(0).get("gender")).isNull();
        }

        @Test
        @DisplayName("extra cells beyond the headers are ignored")
        void longRow() {
            var parsed = read(HEADER + "2026/001,Asha,Verma,2015-04-03,female,extra,more\n");

            assertThat(parsed.rows().get(0)).hasSize(5);
        }
    }

    @Nested
    @DisplayName("Refusals")
    class Refusals {

        @Test
        @DisplayName("an empty file is refused")
        void emptyFile() {
            assertThatThrownBy(() -> read(""))
                    .isInstanceOf(ApiExceptions.BusinessRule.class)
                    .hasMessageContaining("empty");
        }

        @Test
        @DisplayName("a missing required column names which one")
        void missingRequiredColumn() {
            assertThatThrownBy(() -> read(
                    "admission_number,first_name,date_of_birth,gender\n"
                            + "2026/001,Asha,2015-04-03,female\n"))
                    .isInstanceOf(ApiExceptions.BusinessRule.class)
                    .hasMessageContaining("last_name");
        }

        @Test
        @DisplayName("several missing columns are all named")
        void missingSeveral() {
            assertThatThrownBy(() -> read("admission_number,first_name\nx,y\n"))
                    .isInstanceOf(ApiExceptions.BusinessRule.class)
                    .hasMessageContaining("last_name")
                    .hasMessageContaining("date_of_birth")
                    .hasMessageContaining("gender");
        }

        @Test
        @DisplayName("a file over the row limit is refused rather than processed")
        void tooManyRows() {
            StringBuilder csv = new StringBuilder(HEADER);
            for (int i = 0; i < 12; i++) {
                csv.append("2026/").append(i).append(",A,B,2015-04-03,male\n");
            }

            assertThatThrownBy(() -> CsvReader.read(
                    new ByteArrayInputStream(csv.toString().getBytes(StandardCharsets.UTF_8)), 10))
                    .isInstanceOf(ApiExceptions.BusinessRule.class)
                    .hasMessageContaining("more than 10 rows");
        }

        @Test
        @DisplayName("a header-only file parses to no rows rather than failing")
        void headerOnly() {
            var parsed = read(HEADER);

            assertThat(parsed.isEmpty()).isTrue();
            assertThat(parsed.headers()).hasSize(5);
        }
    }
}
