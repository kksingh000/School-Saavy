package com.schoolsaavy.schema;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Cross-checks every JPA mapping against the Flyway baseline.
 *
 * <h2>Why this exists</h2>
 * There is no database on this machine, so Hibernate's {@code ddl-auto: validate}
 * cannot run. Without it, an entity naming a column the schema does not have fails
 * at <b>application startup</b> — in production, on the first deploy, with the
 * whole context refusing to come up.
 *
 * <p>Three bugs of exactly that shape were caught by hand while writing this
 * migration:
 * <ul>
 *   <li>{@code Assessment} maps its year as {@code academicYearRef}, not
 *       {@code academicYear}</li>
 *   <li>{@code SchoolModule} nests its {@code Status} enum rather than exposing a
 *       top-level {@code ModuleStatus}</li>
 *   <li>{@code School} stores a boolean {@code active}, not a status enum</li>
 * </ul>
 * Each was found by reading the entity before trusting the query. This test does
 * that reading mechanically, for every entity, on every build.
 *
 * <h2>What it does not do</h2>
 * It checks <b>names</b>: that the table exists and every mapped column is
 * declared. It does not check types, nullability, lengths, or that a deployed
 * database actually matches the baseline. It is not a replacement for
 * {@code ddl-auto: validate} — it is the part of that check which can be run
 * without a database, and it should be deleted the day the real one can run.
 */
class EntitySchemaConsistencyTest {

    /** Real newline: a literal %n inside a substituted argument is not expanded. */
    private static final String NL = System.lineSeparator() + "  ";

    private static SchemaSnapshot schema;
    private static List<EntityMappingScanner.EntityMapping> entities;

    @BeforeAll
    static void loadSchema() {
        schema = SchemaSnapshot.fromBaseline();
        entities = EntityMappingScanner.scan();
    }

    @Test
    @DisplayName("the baseline parses into a plausible number of tables")
    void baselineParses() {
        // A parser that silently matched nothing would make every other assertion
        // in this class vacuously pass.
        assertThat(schema.tableCount())
                .as("the baseline should declare roughly 50 tables")
                .isGreaterThan(40);

        assertThat(schema.hasTable("students")).isTrue();
        assertThat(schema.hasColumn("students", "admission_number")).isTrue();
        assertThat(schema.hasColumn("students", "deleted_at")).isTrue();
    }

    @Test
    @DisplayName("every entity was found by the scanner")
    void entitiesFound() {
        // Pinned rather than bounded: an entity that silently stops being scanned
        // stops being checked, and a >= assertion would not notice.
        // 53 entities against the source's 51 Eloquent models — the extra two are
        // pivot tables the source treats as bare relations.
        assertThat(names(entities))
                .as("the scanner should find every @Entity under com.schoolsaavy")
                .hasSize(53);
    }

    /** Simple names, so a failure prints something a person can read. */
    private static List<String> names(List<EntityMappingScanner.EntityMapping> mappings) {
        return mappings.stream().map(m -> m.type().getSimpleName()).sorted().toList();
    }

    @Test
    @DisplayName("every entity maps to a table the baseline declares")
    void everyEntityHasATable() {
        List<String> missing = new ArrayList<>();

        for (var entity : entities) {
            if (!schema.hasTable(entity.table())) {
                missing.add(entity.type().getSimpleName() + " → `" + entity.table() + "`");
            }
        }

        assertThat(missing)
                .as("these entities map to tables that do not exist in the baseline:%n  %s",
                        String.join(NL, missing))
                .isEmpty();
    }

    /**
     * The one that would have caught all three hand-found bugs.
     *
     * <p>Reports every mismatch at once rather than failing on the first, so one
     * run tells you everything to fix.
     */
    @Test
    @DisplayName("every mapped column exists in its table")
    void everyColumnExists() {
        List<String> problems = new ArrayList<>();

        for (var entity : entities) {
            if (!schema.hasTable(entity.table())) {
                continue;   // reported by everyEntityHasATable
            }

            for (var column : entity.columns()) {
                if (!schema.hasColumn(entity.table(), column.name())) {
                    problems.add(String.format(
                            "%s.%s → `%s`.`%s` (declared on %s)",
                            entity.type().getSimpleName(), column.field(),
                            entity.table(), column.name(),
                            column.declaringClass().getSimpleName()));
                }
            }
        }

        assertThat(problems)
                .as("these mappings name columns the baseline does not declare — "
                        + "each would fail at application startup:%n  %s",
                        String.join(NL, problems))
                .isEmpty();
    }

    @Test
    @DisplayName("the shared base classes map onto every table that uses them")
    void baseEntityColumnsExist() {
        List<String> problems = new ArrayList<>();

        for (var entity : entities) {
            if (!schema.hasTable(entity.table())) {
                continue;
            }

            // A base class naming a column no table has would break every entity
            // at once, so it is worth calling out separately from the general case.
            for (var column : entity.columns()) {
                boolean fromBase = column.declaringClass().getSimpleName().endsWith("Entity");

                if (fromBase && !schema.hasColumn(entity.table(), column.name())) {
                    problems.add(entity.table() + " lacks `" + column.name()
                            + "` required by " + column.declaringClass().getSimpleName());
                }
            }
        }

        assertThat(problems)
                .as("inherited columns missing from their tables:%n  %s",
                        String.join(NL, problems))
                .isEmpty();
    }

    @Test
    @DisplayName("no two entities claim the same table")
    void noDuplicateTableMappings() {
        var byTable = new java.util.LinkedHashMap<String, List<String>>();

        for (var entity : entities) {
            byTable.computeIfAbsent(entity.table().toLowerCase(java.util.Locale.ROOT),
                    k -> new ArrayList<>()).add(entity.type().getSimpleName());
        }

        List<String> clashes = byTable.entrySet().stream()
                .filter(e -> e.getValue().size() > 1)
                .map(e -> e.getKey() + " ← " + String.join(", ", e.getValue()))
                .toList();

        assertThat(clashes)
                .as("two entities mapping the same table is almost always a copy-paste "
                        + "error in @Table:%n  %s", String.join(NL, clashes))
                .isEmpty();
    }

    /**
     * Every baseline table is either mapped by an entity or listed here as
     * deliberately unmapped, with the reason.
     *
     * <p>The reverse direction of the other checks, and the one that catches a
     * <i>missing</i> port rather than a broken one. Four of these were worth
     * chasing down: the source carries two parallel fee subsystems, and only one
     * of them is reachable.
     */
    @Test
    @DisplayName("every baseline table is mapped, or deliberately not")
    void tableCoverageIsAccountedFor() {
        var mapped = entities.stream()
                .map(e -> e.table().toLowerCase(java.util.Locale.ROOT))
                .collect(java.util.stream.Collectors.toSet());

        var deliberatelyUnmapped = java.util.Set.of(
                // Laravel's own infrastructure. Replaced rather than ported:
                // caching is Redis via Spring Cache, sessions do not exist in a
                // token-authenticated API, and the queue is Spring's @Async plus
                // scheduled sweeps.
                "cache", "cache_locks", "sessions",
                "jobs", "job_batches", "failed_jobs",

                // Laravel 10's reset table, superseded by password_reset_tokens
                // (which IS mapped). No code in the source touches this one.
                "password_resets",

                // Created by a migration and referenced by nothing at all — no
                // model, no controller, no seeder.
                "unit_test_results",

                // The dead half of the fee system. The source declares FeePayment
                // and FeeAllocation models, but every route that would reach them
                // (FeePaymentController, FeeStructureController) is commented out
                // in routes/admin.php, and the StudentFee model they hang off
                // targets a student_fees table whose migration is also commented
                // out — so that path cannot execute even if it were routed.
                // The live path is routes/fee-management.php ->
                // FeeManagementController -> Payment + PaymentAllocation, which is
                // what this migration ports.
                "fee_payments", "fee_allocations");

        var unaccounted = schema.tableNames().stream()
                .filter(t -> !mapped.contains(t))
                .filter(t -> !deliberatelyUnmapped.contains(t))
                .sorted()
                .toList();

        assertThat(unaccounted)
                .as("baseline tables with neither an entity nor a documented reason "
                        + "for not having one:%n  %s", String.join(NL, unaccounted))
                .isEmpty();

        // The exclusion list must not rot into a licence to skip new tables: if one
        // of these gains an entity later, the list should shrink with it.
        var excludedButMapped = deliberatelyUnmapped.stream()
                .filter(mapped::contains)
                .sorted()
                .toList();

        assertThat(excludedButMapped)
                .as("these tables are now mapped and should be removed from the "
                        + "deliberately-unmapped list: %s", excludedButMapped)
                .isEmpty();
    }
}
