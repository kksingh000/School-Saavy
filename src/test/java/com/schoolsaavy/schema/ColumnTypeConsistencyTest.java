package com.schoolsaavy.schema;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.persistence.Convert;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks that each mapped field's Java type can actually hold what its column
 * stores.
 *
 * <p>The layer above {@link EntitySchemaConsistencyTest}, which checks only that
 * the names line up. A field can name a column that exists and still be wrong
 * about it — a {@code LocalDateTime} on a {@code DATE} column invents a time of
 * day, an {@code Integer} on a {@code BIGINT} overflows past two billion, and a
 * {@code Double} on a {@code DECIMAL} turns money into binary floating point.
 *
 * <p>The rules below are deliberately permissive: they encode which pairings are
 * <b>wrong</b>, not which are stylish. An unknown Java type is reported rather than
 * failed, so a new mapping style gets a rule instead of a red build with no
 * explanation.
 *
 * <p><b>Still not {@code ddl-auto: validate}.</b> This compares against the
 * baseline SQL, not against a live database, and says nothing about lengths,
 * defaults, indexes or charset.
 */
class ColumnTypeConsistencyTest {

    /** Real newline: a literal %n inside a substituted argument is not expanded. */
    private static final String NL = System.lineSeparator() + "  ";

    private static SchemaSnapshot schema;
    private static List<EntityMappingScanner.EntityMapping> entities;

    @BeforeAll
    static void load() {
        schema = SchemaSnapshot.fromBaseline();
        entities = EntityMappingScanner.scan();
    }

    private static final Set<String> TEXTUAL =
            Set.of("VARCHAR", "CHAR", "TEXT", "TINYTEXT", "MEDIUMTEXT", "LONGTEXT", "ENUM");

    private static final Set<String> INTEGRAL =
            Set.of("BIGINT", "INT", "INTEGER", "MEDIUMINT", "SMALLINT", "TINYINT");

    private static final Set<String> TIMESTAMPS = Set.of("TIMESTAMP", "DATETIME");

    /** A JSON document may be stored as JSON or, in older Laravel schemas, as text. */
    private static final Set<String> DOCUMENT =
            Set.of("JSON", "TEXT", "MEDIUMTEXT", "LONGTEXT");

    /**
     * The checks below must actually be looking at something.
     *
     * <p>Each of them passes trivially over an empty list, so a scanner or parser
     * change that stopped producing matches would leave three green tests that
     * verify nothing. These counts are the floor.
     */
    @Test
    @DisplayName("the type checks have columns to check")
    void checksAreNotVacuous() {
        long mappedColumns = entities.stream()
                .flatMap(e -> e.columns().stream()
                        .filter(c -> schema.column(e.table(), c.name()) != null))
                .count();

        long decimals = 0;
        for (var entity : entities) {
            for (var mapped : entity.columns()) {
                var column = schema.column(entity.table(), mapped.name());
                if (column != null && "DECIMAL".equals(column.type())) {
                    decimals++;
                }
            }
        }

        assertThat(mappedColumns)
                .as("columns reaching the type rules")
                .isGreaterThan(400);

        assertThat(decimals)
                .as("DECIMAL columns reaching the money rule")
                .isGreaterThan(10);
    }

    @Test
    @DisplayName("every mapped column's Java type can hold what the column stores")
    void typesAreCompatible() {
        List<String> problems = new ArrayList<>();

        for (var entity : entities) {
            for (var mapped : entity.columns()) {
                SchemaSnapshot.ColumnDef column = schema.column(entity.table(), mapped.name());
                if (column == null) {
                    continue;   // reported by EntitySchemaConsistencyTest
                }

                String complaint = check(mapped.member(), column);
                if (complaint != null) {
                    problems.add(String.format("%s.%s → `%s`.`%s` %s(%s): %s",
                            entity.type().getSimpleName(), mapped.field(),
                            entity.table(), column.name(), column.type(), column.args(),
                            complaint));
                }
            }
        }

        assertThat(problems)
                .as("Java types that cannot faithfully hold their column:%n  %s",
                        String.join(NL, problems))
                .isEmpty();
    }

    /**
     * A nullable column must not map to a Java primitive.
     *
     * <p>Hibernate cannot put null in an {@code int}. Depending on version it either
     * throws on load or quietly substitutes zero, and a zero that means "no value" is
     * indistinguishable from a zero that means zero.
     */
    @Test
    @DisplayName("no nullable column maps to a Java primitive")
    void nullableColumnsAreNotPrimitives() {
        List<String> problems = new ArrayList<>();

        for (var entity : entities) {
            for (var mapped : entity.columns()) {
                SchemaSnapshot.ColumnDef column = schema.column(entity.table(), mapped.name());

                if (column == null || !column.nullable()) {
                    continue;
                }
                Class<?> type = mapped.member().getType();

                if (type.isPrimitive()) {
                    problems.add(entity.type().getSimpleName() + "." + mapped.field()
                            + " is " + type.getName() + " but `" + entity.table() + "`.`"
                            + column.name() + "` is nullable");
                }
            }
        }

        assertThat(problems)
                .as("primitives on nullable columns:%n  %s", String.join(NL, problems))
                .isEmpty();
    }

    /**
     * Money must not be a floating-point type.
     *
     * <p>Called out separately from the general type check because it is the one
     * mismatch that produces plausible-looking wrong numbers rather than an error —
     * and every {@code DECIMAL} in this schema is an amount of money.
     */
    @Test
    @DisplayName("every DECIMAL column maps to BigDecimal")
    void moneyIsBigDecimal() {
        List<String> problems = new ArrayList<>();

        for (var entity : entities) {
            for (var mapped : entity.columns()) {
                SchemaSnapshot.ColumnDef column = schema.column(entity.table(), mapped.name());

                if (column == null || !"DECIMAL".equals(column.type())) {
                    continue;
                }
                Class<?> type = mapped.member().getType();

                if (type != BigDecimal.class) {
                    problems.add(entity.type().getSimpleName() + "." + mapped.field()
                            + " is " + type.getSimpleName() + " on `" + entity.table()
                            + "`.`" + column.name() + "` DECIMAL(" + column.args() + ")");
                }
            }
        }

        assertThat(problems)
                .as("money held in something other than BigDecimal:%n  %s",
                        String.join(NL, problems))
                .isEmpty();
    }


    /**
     * A JSON column needs Hibernate's JSON type, however it was spelled.
     *
     * <p>Without {@code @Type(JsonType.class)} a {@code Map} or {@code List} field
     * on a JSON column is not a mapping Hibernate understands — it fails at startup
     * at best, and serialises to something unreadable by the PHP application at
     * worst.
     *
     * <p>This exists because a manual audit of the JSON columns first looked like a
     * repeat of A64: Modules 1–6 write {@code @Type(JsonType.class)} while
     * Modules 7–9 write {@code @org.hibernate.annotations.Type(JsonType.class)}, and
     * a grep for the short form reported 30 fields as unannotated. They were fine —
     * the two spellings are the same annotation. Reflection cannot be fooled that
     * way, which is the point of checking it here rather than by eye.
     */
    @Test
    @DisplayName("every JSON column maps through Hibernate's JSON type")
    void jsonColumnsUseJsonType() {
        List<String> problems = new ArrayList<>();
        int checked = 0;

        for (var entity : entities) {
            for (var mapped : entity.columns()) {
                SchemaSnapshot.ColumnDef column = schema.column(entity.table(), mapped.name());

                if (column == null || !"JSON".equals(column.type())) {
                    continue;
                }
                checked++;
                Field field = mapped.member();

                if (!field.isAnnotationPresent(org.hibernate.annotations.Type.class)
                        && !field.isAnnotationPresent(Convert.class)) {
                    problems.add(entity.type().getSimpleName() + "." + mapped.field()
                            + " (" + field.getType().getSimpleName() + ") on `"
                            + entity.table() + "`.`" + column.name() + "` JSON");
                }
            }
        }

        assertThat(checked)
                .as("JSON columns reaching this check")
                .isGreaterThan(30);

        assertThat(problems)
                .as("JSON columns with no JSON type mapping:%n  %s",
                        String.join(NL, problems))
                .isEmpty();
    }

    /**
     * Soft deletion is all-or-nothing per table.
     *
     * <p>An entity on a table with {@code deleted_at} that does not extend
     * {@code SoftDeletableEntity} ignores the column entirely: its queries return
     * rows the PHP application considers deleted, and its own deletes are permanent.
     * The reverse — extending it on a table without the column — cannot even start.
     */
    @Test
    @DisplayName("entities match their table's soft-delete support")
    void softDeleteMatchesTheSchema() {
        List<String> problems = new ArrayList<>();

        for (var entity : entities) {
            if (!schema.hasTable(entity.table())) {
                continue;
            }
            boolean tableSupports = schema.hasColumn(entity.table(), "deleted_at");
            boolean entityDeclares = entity.columns().stream()
                    .anyMatch(c -> "deleted_at".equalsIgnoreCase(c.name()));

            if (tableSupports && !entityDeclares) {
                problems.add(entity.type().getSimpleName() + " ignores `" + entity.table()
                        + "`.`deleted_at` — it would read and hard-delete soft-deleted rows");
            } else if (!tableSupports && entityDeclares) {
                problems.add(entity.type().getSimpleName() + " maps deleted_at but `"
                        + entity.table() + "` has no such column");
            }
        }

        assertThat(problems)
                .as("soft-delete mismatches:%n  %s", String.join(NL, problems))
                .isEmpty();
    }

    // -------------------------------------------------------------------------

    /** Returns a complaint, or null when the pairing is fine. */
    private static String check(Field field, SchemaSnapshot.ColumnDef column) {
        Class<?> type = field.getType();
        String sql = column.type();

        // A converter decides the stored representation itself; its own round trip
        // is covered by EnumMappingConsistencyTest.
        if (field.isAnnotationPresent(Convert.class)) {
            return null;
        }

        // An association maps to its target's primary key, so the column must match
        // that key's type rather than the entity type — and "integer" is not a safe
        // assumption: admin_menus is keyed by a VARCHAR slug.
        if (field.isAnnotationPresent(ManyToOne.class)
                || field.isAnnotationPresent(OneToOne.class)
                || field.isAnnotationPresent(JoinColumn.class)) {

            Class<?> keyType = primaryKeyTypeOf(type);
            if (keyType == null) {
                return "cannot find an @Id on " + type.getSimpleName();
            }
            return scalarComplaint(keyType, column,
                    "the foreign key must match " + type.getSimpleName() + "'s @Id ("
                            + keyType.getSimpleName() + "): ");
        }

        if (type.isEnum()) {
            return TEXTUAL.contains(sql) ? null
                    : "an enum needs a textual column";
        }

        if (type == String.class) {
            return TEXTUAL.contains(sql) || "JSON".equals(sql) ? null
                    : "a String cannot hold " + sql;
        }

        if (type == Boolean.class || type == boolean.class) {
            if (!"TINYINT".equals(sql)) {
                return "a boolean needs TINYINT(1)";
            }
            return column.isBooleanish() ? null
                    : "TINYINT(" + column.args() + ") is a small integer, not a boolean — "
                      + "values above 1 would be flattened";
        }

        if (type == Long.class || type == long.class) {
            return INTEGRAL.contains(sql) ? null : "a long cannot hold " + sql;
        }

        if (type == Integer.class || type == int.class) {
            if (!INTEGRAL.contains(sql)) {
                return "an int cannot hold " + sql;
            }
            return "BIGINT".equals(sql)
                    ? "BIGINT exceeds int's range — use Long"
                    : null;
        }

        if (type == Double.class || type == double.class
                || type == Float.class || type == float.class) {
            return "DECIMAL".equals(sql)
                    ? "binary floating point cannot represent DECIMAL exactly — use BigDecimal"
                    : null;
        }

        if (type == BigDecimal.class) {
            return "DECIMAL".equals(sql) || INTEGRAL.contains(sql) ? null
                    : "BigDecimal on a " + sql + " column";
        }

        if (type == Instant.class || type == LocalDateTime.class
                || type == OffsetDateTime.class || type == ZonedDateTime.class) {
            if (TIMESTAMPS.contains(sql)) {
                return null;
            }
            return "DATE".equals(sql)
                    ? "a date-time on a DATE column invents a time of day"
                    : "a date-time cannot be stored in " + sql;
        }

        if (type == LocalDate.class) {
            if ("DATE".equals(sql)) {
                return null;
            }
            return TIMESTAMPS.contains(sql)
                    ? "a LocalDate on a " + sql + " column discards the stored time"
                    : "a date cannot be stored in " + sql;
        }

        if (type == LocalTime.class) {
            return "TIME".equals(sql) ? null : "a time cannot be stored in " + sql;
        }

        if (isDocument(type)) {
            return DOCUMENT.contains(sql) ? null
                    : "a structured value needs a JSON or text column";
        }

        if (type == byte[].class) {
            return sql.endsWith("BLOB") || "BINARY".equals(sql) || "VARBINARY".equals(sql)
                    ? null : "bytes need a binary column";
        }

        // Deliberately not a failure. An unmapped Java type means this test needs a
        // new rule, and saying so is more useful than failing with no explanation.
        return null;
    }

    /**
     * The rule table must actually cover the codebase.
     *
     * <p>Without this, adding a field of some unhandled type would fall through
     * {@link #check} to a silent pass, and the coverage of the whole class would
     * quietly erode.
     */
    @Test
    @DisplayName("every mapped field's Java type has a rule")
    void everyTypeIsCovered() {
        List<String> uncovered = new ArrayList<>();

        for (var entity : entities) {
            for (var mapped : entity.columns()) {
                Field field = mapped.member();

                if (field.isAnnotationPresent(Convert.class)
                        || field.isAnnotationPresent(ManyToOne.class)
                        || field.isAnnotationPresent(OneToOne.class)
                        || field.isAnnotationPresent(JoinColumn.class)) {
                    continue;
                }
                if (!hasRule(field.getType())) {
                    uncovered.add(entity.type().getSimpleName() + "." + mapped.field()
                            + " is " + field.getType().getName());
                }
            }
        }

        assertThat(uncovered)
                .as("Java types with no rule in this test — add one rather than "
                        + "leaving them unchecked:%n  %s", String.join(NL, uncovered))
                .isEmpty();
    }

    private static boolean hasRule(Class<?> type) {
        return type.isEnum()
                || isDocument(type)
                || type == String.class
                || type == Boolean.class || type == boolean.class
                || type == Long.class || type == long.class
                || type == Integer.class || type == int.class
                || type == Double.class || type == double.class
                || type == Float.class || type == float.class
                || type == BigDecimal.class
                || type == Instant.class || type == LocalDateTime.class
                || type == OffsetDateTime.class || type == ZonedDateTime.class
                || type == LocalDate.class || type == LocalTime.class
                || type == byte[].class;
    }

    /**
     * Whether the type holds a structured document rather than a scalar.
     *
     * <p>{@code JsonNode} is the codebase's representation for Laravel's
     * {@code JSON} columns (via {@code JsonType}); {@code Map} and {@code Collection}
     * cover the few places a concrete shape is used instead.
     */
    private static boolean isDocument(Class<?> type) {
        return Map.class.isAssignableFrom(type)
                || Collection.class.isAssignableFrom(type)
                || JsonNode.class.isAssignableFrom(type);
    }

    /**
     * The Java type of an entity's {@code @Id}, walking up to its mapped
     * superclass — {@code BaseEntity} declares the id for most entities, but
     * {@code AdminMenu} declares its own {@code String} one.
     */
    private static Class<?> primaryKeyTypeOf(Class<?> entity) {
        for (Class<?> current = entity; current != null && current != Object.class;
             current = current.getSuperclass()) {

            for (Field field : current.getDeclaredFields()) {
                if (field.isAnnotationPresent(Id.class)) {
                    return field.getType();
                }
            }
        }
        return null;
    }

    /** {@link #check}'s scalar rules, reusable for a foreign key's target type. */
    private static String scalarComplaint(Class<?> keyType, SchemaSnapshot.ColumnDef column,
                                          String prefix) {
        String sql = column.type();

        if (keyType == Long.class || keyType == long.class
                || keyType == Integer.class || keyType == int.class) {
            return INTEGRAL.contains(sql) ? null : prefix + sql + " is not an integer column";
        }
        if (keyType == String.class) {
            return TEXTUAL.contains(sql) ? null : prefix + sql + " is not a textual column";
        }
        return null;
    }
}
