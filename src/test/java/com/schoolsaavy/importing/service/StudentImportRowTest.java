package com.schoolsaavy.importing.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins student-import parsing.
 *
 * <p>The input is a spreadsheet typed by a human, so the hostile and sloppy cases
 * are the normal ones: blank cells, odd casing, dates in the wrong format. What
 * matters is that a bad row is reported precisely rather than silently dropped or
 * silently half-imported.
 */
class StudentImportRowTest {

    private static Map<String, String> row(String... pairs) {
        Map<String, String> values = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            values.put(pairs[i], pairs[i + 1]);
        }
        return values;
    }

    /** A row with every required column filled correctly. */
    private static Map<String, String> minimal() {
        return row(
                "admission_number", "2026/001",
                "first_name", "Asha",
                "last_name", "Verma",
                "date_of_birth", "2015-04-03",
                "gender", "female");
    }

    @Nested
    @DisplayName("Required columns")
    class Required {

        @Test
        @DisplayName("a complete minimal row parses")
        void minimalRow() {
            var result = StudentImportRow.parse(minimal());

            assertThat(result.isValid()).isTrue();
            assertThat(result.row().admissionNumber()).isEqualTo("2026/001");
            assertThat(result.row().firstName()).isEqualTo("Asha");
            assertThat(result.row().dateOfBirth()).isEqualTo(LocalDate.parse("2015-04-03"));
        }

        @Test
        @DisplayName("a missing required column is reported by name")
        void missingColumn() {
            var values = minimal();
            values.remove("first_name");

            var result = StudentImportRow.parse(values);

            assertThat(result.isValid()).isFalse();
            assertThat(result.errors()).containsExactly("first_name is required");
        }

        @Test
        @DisplayName("a blank cell counts as missing")
        void blankCell() {
            var values = minimal();
            values.put("last_name", "   ");

            assertThat(StudentImportRow.parse(values).errors())
                    .containsExactly("last_name is required");
        }

        @Test
        @DisplayName("every problem is reported, not just the first")
        void collectsAllErrors() {
            var result = StudentImportRow.parse(row(
                    "admission_number", "",
                    "first_name", "",
                    "date_of_birth", "not-a-date",
                    "gender", "unclear"));

            // A person fixing a spreadsheet should see all of it in one pass.
            assertThat(result.errors()).hasSize(5);
            assertThat(result.errors()).contains(
                    "admission_number is required",
                    "first_name is required",
                    "last_name is required",
                    "date_of_birth must be a date in YYYY-MM-DD format",
                    "gender must be one of: male, female, other");
        }

        @Test
        @DisplayName("values are trimmed")
        void trimsValues() {
            var values = minimal();
            values.put("first_name", "  Asha  ");

            assertThat(StudentImportRow.parse(values).row().firstName()).isEqualTo("Asha");
        }
    }

    @Nested
    @DisplayName("Dates")
    class Dates {

        @Test
        @DisplayName("only YYYY-MM-DD is accepted")
        void singleFormat() {
            var values = minimal();
            values.put("date_of_birth", "03/04/2015");

            // Refused rather than guessed: 03/04 is March in one convention and
            // April in another, and a child's date of birth is not worth guessing.
            assertThat(StudentImportRow.parse(values).errors())
                    .containsExactly("date_of_birth must be a date in YYYY-MM-DD format");
        }

        @Test
        @DisplayName("admission_date is optional")
        void admissionDateOptional() {
            var result = StudentImportRow.parse(minimal());

            assertThat(result.isValid()).isTrue();
            assertThat(result.row().admissionDate()).isNull();
        }

        @Test
        @DisplayName("a malformed optional date is still an error, not ignored")
        void malformedOptionalDate() {
            var values = minimal();
            values.put("admission_date", "yesterday");

            assertThat(StudentImportRow.parse(values).errors())
                    .containsExactly("admission_date must be a date in YYYY-MM-DD format");
        }
    }

    @Nested
    @DisplayName("Gender normalisation")
    class Gender {

        @Test
        @DisplayName("common spellings and casings are accepted")
        void accepted() {
            for (String input : new String[]{"Male", "MALE", "m", "M"}) {
                var values = minimal();
                values.put("gender", input);
                assertThat(StudentImportRow.parse(values).row().gender())
                        .as("input %s", input)
                        .isEqualTo("male");
            }
        }

        @Test
        @DisplayName("female and other normalise too")
        void otherValues() {
            var female = minimal();
            female.put("gender", "F");
            assertThat(StudentImportRow.parse(female).row().gender()).isEqualTo("female");

            var other = minimal();
            other.put("gender", "Other");
            assertThat(StudentImportRow.parse(other).row().gender()).isEqualTo("other");
        }

        @Test
        @DisplayName("anything else is rejected rather than stored verbatim")
        void rejected() {
            var values = minimal();
            values.put("gender", "prefer not to say");

            assertThat(StudentImportRow.parse(values).isValid()).isFalse();
        }
    }

    @Nested
    @DisplayName("A54 — parent blocks are checked per row")
    class Parents {

        @Test
        @DisplayName("a name with an email builds a parent block")
        void completeParent() {
            var values = minimal();
            values.put("father_name", "Ravi Verma");
            values.put("father_email", "Ravi.Verma@Example.COM");
            values.put("father_phone", "9876543210");

            var result = StudentImportRow.parse(values);

            assertThat(result.isValid()).isTrue();
            assertThat(result.row().father().name()).isEqualTo("Ravi Verma");
            assertThat(result.row().father().email())
                    .as("emails are lower-cased so duplicate accounts are not created by casing")
                    .isEqualTo("ravi.verma@example.com");
        }

        @Test
        @DisplayName("a name WITHOUT an email is an error on that row")
        void nameWithoutEmail() {
            var values = minimal();
            values.put("father_name", "Ravi Verma");
            values.put("father_email", "");

            // The source checks this at header level only, so this row would
            // import the student and silently create no parent.
            var result = StudentImportRow.parse(values);

            assertThat(result.isValid()).isFalse();
            assertThat(result.errors()).containsExactly(
                    "father_name was given without father_email; "
                            + "an email is required to create the parent account");
        }

        @Test
        @DisplayName("an email with no name is ignored, not an error")
        void emailWithoutName() {
            var values = minimal();
            values.put("mother_email", "someone@example.com");

            // There is nobody to create an account for.
            var result = StudentImportRow.parse(values);

            assertThat(result.isValid()).isTrue();
            assertThat(result.row().mother()).isNull();
        }

        @Test
        @DisplayName("a malformed email is rejected")
        void malformedEmail() {
            var values = minimal();
            values.put("guardian_name", "A Guardian");
            values.put("guardian_email", "not-an-email");

            assertThat(StudentImportRow.parse(values).errors())
                    .containsExactly("guardian_email is not a valid email address");
        }

        @Test
        @DisplayName("all three blocks can be present at once")
        void threeParents() {
            var values = minimal();
            values.put("father_name", "F");
            values.put("father_email", "f@example.com");
            values.put("mother_name", "M");
            values.put("mother_email", "m@example.com");
            values.put("guardian_name", "G");
            values.put("guardian_email", "g@example.com");

            var result = StudentImportRow.parse(values);

            assertThat(result.row().parents()).hasSize(3);
            assertThat(result.row().parents().stream().map(p -> p.relationship()))
                    .containsExactly("father", "mother", "guardian");
        }

        @Test
        @DisplayName("a row with no parents at all is valid")
        void noParents() {
            var result = StudentImportRow.parse(minimal());

            assertThat(result.isValid()).isTrue();
            assertThat(result.row().parents()).isEmpty();
        }
    }

    @Nested
    @DisplayName("Class placement")
    class Placement {

        @Test
        @DisplayName("a class name and section are carried through")
        void withPlacement() {
            var values = minimal();
            values.put("class_name", "5");
            values.put("class_section", "A");
            values.put("roll_number", "12");

            var result = StudentImportRow.parse(values);

            assertThat(result.row().hasClassPlacement()).isTrue();
            assertThat(result.row().rollNumber()).isEqualTo(12);
        }

        @Test
        @DisplayName("a section without a class name is an error")
        void sectionWithoutClass() {
            var values = minimal();
            values.put("class_section", "A");

            // Silently ignoring it would leave the student unenrolled with no
            // explanation of why.
            assertThat(StudentImportRow.parse(values).errors())
                    .containsExactly("class_section was given without class_name");
        }

        @Test
        @DisplayName("no placement at all is valid")
        void withoutPlacement() {
            var result = StudentImportRow.parse(minimal());

            assertThat(result.isValid()).isTrue();
            assertThat(result.row().hasClassPlacement()).isFalse();
        }

        @Test
        @DisplayName("a non-numeric roll number is rejected")
        void badRollNumber() {
            var values = minimal();
            values.put("class_name", "5");
            values.put("roll_number", "twelve");

            assertThat(StudentImportRow.parse(values).errors())
                    .containsExactly("roll_number must be a number");
        }

        @Test
        @DisplayName("a zero or negative roll number is rejected")
        void nonPositiveRollNumber() {
            var values = minimal();
            values.put("class_name", "5");
            values.put("roll_number", "0");

            assertThat(StudentImportRow.parse(values).errors())
                    .containsExactly("roll_number must be a positive number");
        }
    }

    @Nested
    @DisplayName("Template")
    class Template {

        @Test
        @DisplayName("the template carries every required column")
        void templateCoversRequired() {
            assertThat(StudentImportRow.TEMPLATE_HEADERS)
                    .containsAll(StudentImportRow.REQUIRED_HEADERS);
        }

        @Test
        @DisplayName("the required set is the source's five")
        void requiredSet() {
            assertThat(StudentImportRow.REQUIRED_HEADERS).containsExactly(
                    "admission_number", "first_name", "last_name", "date_of_birth", "gender");
        }

        @Test
        @DisplayName("the template has no duplicate columns")
        void noDuplicates() {
            assertThat(StudentImportRow.TEMPLATE_HEADERS)
                    .doesNotHaveDuplicates();
        }
    }
}
