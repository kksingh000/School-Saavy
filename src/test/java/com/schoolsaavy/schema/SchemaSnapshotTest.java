package com.schoolsaavy.schema;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tests the parser that {@link EntitySchemaConsistencyTest} depends on.
 *
 * <p>Without these, a parser bug that made {@code hasColumn} return true for
 * everything — or that matched no tables at all — would turn the whole schema
 * cross-check into a no-op that reports success forever. These pin the two
 * failure directions that matter: it must find real columns, and it must
 * <b>not</b> find columns that are absent.
 */
class SchemaSnapshotTest {

    private static final String SQL = """
            -- a comment that should be ignored
            CREATE TABLE `students` (
              `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
              `school_id` BIGINT UNSIGNED NOT NULL,
              `admission_number` VARCHAR(255) NOT NULL,
              `date_of_birth` DATE NULL DEFAULT NULL,
              `deleted_at` TIMESTAMP NULL DEFAULT NULL,
              PRIMARY KEY (`id`),
              UNIQUE KEY `students_admission_number_unique` (`admission_number`),
              KEY `students_school_id_idx` (`school_id`),
              CONSTRAINT `students_school_id_foreign` FOREIGN KEY (`school_id`)
                REFERENCES `schools` (`id`) ON DELETE CASCADE
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

            CREATE TABLE `school_settings` (
              `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT,
              `key` VARCHAR(255) NOT NULL,
              `type` ENUM('string','int','bool') NOT NULL DEFAULT 'string',
              PRIMARY KEY (`id`)
            ) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
            """;

    private final SchemaSnapshot schema = SchemaSnapshot.parse(SQL);

    @Nested
    @DisplayName("Finding what is there")
    class Present {

        @Test
        @DisplayName("both tables are found")
        void tables() {
            assertThat(schema.tableNames()).containsExactly("students", "school_settings");
            assertThat(schema.tableCount()).isEqualTo(2);
        }

        @Test
        @DisplayName("every column of a table is found")
        void columns() {
            assertThat(schema.columnsOf("students"))
                    .containsExactly("id", "school_id", "admission_number",
                            "date_of_birth", "deleted_at");
        }

        @Test
        @DisplayName("a reserved word used as a column name is found")
        void reservedWord() {
            // Pairs with the scanner's unquoting: the entity writes `key`,
            // the schema writes `key`, and both must reduce to key.
            assertThat(schema.hasColumn("school_settings", "key")).isTrue();
        }

        @Test
        @DisplayName("lookups are case-insensitive")
        void caseInsensitive() {
            assertThat(schema.hasTable("STUDENTS")).isTrue();
            assertThat(schema.hasColumn("Students", "Admission_Number")).isTrue();
        }

        @Test
        @DisplayName("a column whose type contains commas and quotes is still parsed")
        void enumColumn() {
            // The ENUM(...) list is full of the characters a naive split would trip on.
            assertThat(schema.hasColumn("school_settings", "type")).isTrue();
        }
    }

    @Nested
    @DisplayName("Not finding what is absent")
    class Absent {

        @Test
        @DisplayName("a column that does not exist is reported missing")
        void unknownColumn() {
            // The assertion the entire cross-check rests on. If this ever passes
            // wrongly, every mapping trivially validates.
            assertThat(schema.hasColumn("students", "middle_name")).isFalse();
        }

        @Test
        @DisplayName("a table that does not exist is reported missing")
        void unknownTable() {
            assertThat(schema.hasTable("teachers")).isFalse();
            assertThat(schema.columnsOf("teachers")).isEmpty();
        }

        @Test
        @DisplayName("index and constraint names are not mistaken for columns")
        void keysAreNotColumns() {
            // These are backticked identifiers at the head of a line, which is
            // exactly what a column looks like — the reason NOT_A_COLUMN exists.
            assertThat(schema.hasColumn("students", "students_admission_number_unique"))
                    .isFalse();
            assertThat(schema.hasColumn("students", "students_school_id_idx")).isFalse();
            assertThat(schema.hasColumn("students", "students_school_id_foreign")).isFalse();
        }

        @Test
        @DisplayName("a referenced table's columns do not leak into the referencing one")
        void foreignKeyTargetDoesNotLeak() {
            // `schools` (`id`) appears inside students' body; neither the table nor
            // a stray column may be picked up from it.
            assertThat(schema.hasTable("schools")).isFalse();
        }

        @Test
        @DisplayName("a table's columns do not leak into the next table")
        void tablesDoNotBleed() {
            assertThat(schema.hasColumn("school_settings", "admission_number")).isFalse();
            assertThat(schema.hasColumn("students", "key")).isFalse();
        }
    }

    @Nested
    @DisplayName("The real baseline")
    class Baseline {

        @Test
        @DisplayName("parses and contains the tables the migration is built around")
        void realFile() {
            SchemaSnapshot real = SchemaSnapshot.fromBaseline();

            assertThat(real.tableCount()).isEqualTo(63);
            assertThat(real.hasTable("personal_access_tokens")).isTrue();
            assertThat(real.hasColumn("personal_access_tokens", "token")).isTrue();
            assertThat(real.hasColumn("payments", "transaction_id")).isTrue();

            // The live payments table has no receipt_number — that column belongs
            // to the dead fee_payments branch. Pinned so the distinction stays visible.
            assertThat(real.hasColumn("payments", "receipt_number")).isFalse();
            assertThat(real.hasColumn("fee_payments", "receipt_number")).isTrue();
        }
    }
}
