package com.schoolsaavy.schema;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The tables and columns declared by the Flyway baseline, read straight from the
 * SQL.
 *
 * <p>Exists because there is no database on this machine, so Hibernate's own
 * {@code ddl-auto: validate} cannot run. This reads {@code V1__baseline_laravel_schema.sql}
 * and lets a test assert that every JPA mapping points at a column that actually
 * exists, holds a compatible type, and — for {@code ENUM} columns — accepts exactly
 * the values the mapping will write.
 *
 * <p>It is a deliberately narrow parser: it understands {@code CREATE TABLE} and
 * the column definitions inside it, and ignores keys, constraints and everything
 * else. It is not a SQL parser and does not need to be.
 *
 * <p><b>This is not a substitute for {@code ddl-auto: validate}.</b> It cannot
 * check lengths, defaults, indexes, or that the deployed database actually matches
 * the baseline. It closes three gaps: names, broad types, and enum values.
 */
public final class SchemaSnapshot {

    /**
     * {@code CREATE TABLE `x` ( … ) ENGINE=…;}
     *
     * <p>Non-greedy body match terminated by {@code ) ENGINE}, which every table in
     * the baseline ends with — a plain {@code )} would stop at the first index
     * definition.
     */
    private static final Pattern CREATE_TABLE = Pattern.compile(
            "CREATE TABLE\\s+`([^`]+)`\\s*\\((.*?)\\)\\s*ENGINE=",
            Pattern.DOTALL | Pattern.CASE_INSENSITIVE);

    /**
     * A column line: a backticked name, a type word, and optionally a parenthesised
     * argument list — {@code VARCHAR(255)}, {@code DECIMAL(10,2)},
     * {@code ENUM('a','b')}.
     */
    private static final Pattern COLUMN = Pattern.compile(
            "^\\s*`([^`]+)`\\s+([A-Za-z]+)(\\s*\\(([^)]*)\\))?(.*)$");

    /** Lines that open a key or constraint rather than a column. */
    private static final Pattern NOT_A_COLUMN = Pattern.compile(
            "^\\s*(PRIMARY\\s+KEY|UNIQUE\\s+KEY|KEY|INDEX|CONSTRAINT|FOREIGN\\s+KEY|FULLTEXT)",
            Pattern.CASE_INSENSITIVE);

    /** A single-quoted literal inside an {@code ENUM(...)} argument list. */
    private static final Pattern ENUM_VALUE = Pattern.compile("'((?:[^']|'')*)'");

    private final Map<String, Map<String, ColumnDef>> tables;

    private SchemaSnapshot(Map<String, Map<String, ColumnDef>> tables) {
        this.tables = tables;
    }

    /**
     * One column as the schema declares it.
     *
     * @param type       the bare SQL type word, upper-cased: {@code VARCHAR},
     *                   {@code BIGINT}, {@code ENUM}, …
     * @param args       whatever was in parentheses, verbatim, or empty
     * @param nullable   false when the definition says {@code NOT NULL}
     * @param enumValues the literals of an {@code ENUM(...)}, in declaration order;
     *                   empty for every other type
     */
    public record ColumnDef(String name, String type, String args, boolean nullable,
                            List<String> enumValues) {

        /** The declared width of a {@code VARCHAR(n)} / {@code TINYINT(n)}, if any. */
        public Integer length() {
            String first = args.split(",")[0].trim();
            try {
                return first.isEmpty() ? null : Integer.valueOf(first);
            } catch (NumberFormatException e) {
                return null;
            }
        }

        /**
         * Whether this is MySQL's boolean.
         *
         * <p>Laravel's {@code boolean()} emits {@code TINYINT(1)}. A wider
         * {@code TINYINT} is a small integer, and mapping it to a Java boolean would
         * silently discard every value above 1.
         */
        public boolean isBooleanish() {
            return "TINYINT".equals(type) && Integer.valueOf(1).equals(length());
        }
    }

    /** Reads the baseline migration from the main resources tree. */
    public static SchemaSnapshot fromBaseline() {
        Path baseline = Path.of("src", "main", "resources", "db", "migration",
                "V1__baseline_laravel_schema.sql");

        if (!Files.exists(baseline)) {
            throw new IllegalStateException(
                    "Baseline migration not found at " + baseline.toAbsolutePath()
                            + " — the schema cross-check cannot run.");
        }

        try {
            return parse(Files.readString(baseline, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static SchemaSnapshot parse(String sql) {
        Map<String, Map<String, ColumnDef>> tables = new LinkedHashMap<>();

        Matcher tableMatcher = CREATE_TABLE.matcher(sql);
        while (tableMatcher.find()) {
            String tableName = tableMatcher.group(1).toLowerCase(Locale.ROOT);
            Map<String, ColumnDef> columns = new LinkedHashMap<>();

            for (String line : tableMatcher.group(2).split("\n")) {
                if (NOT_A_COLUMN.matcher(line).find()) {
                    continue;
                }
                Matcher column = COLUMN.matcher(line);
                if (column.find()) {
                    ColumnDef def = toColumn(column);
                    columns.put(def.name().toLowerCase(Locale.ROOT), def);
                }
            }
            tables.put(tableName, columns);
        }
        return new SchemaSnapshot(tables);
    }

    private static ColumnDef toColumn(Matcher m) {
        String name = m.group(1);
        String type = m.group(2).toUpperCase(Locale.ROOT);
        String args = m.group(4) == null ? "" : m.group(4);
        String rest = m.group(5) == null ? "" : m.group(5);

        // Absence of NOT NULL is nullability — MySQL's own default.
        boolean nullable = !rest.toUpperCase(Locale.ROOT).contains("NOT NULL");

        List<String> enumValues = List.of();
        if ("ENUM".equals(type) || "SET".equals(type)) {
            List<String> values = new ArrayList<>();
            Matcher v = ENUM_VALUE.matcher(args);
            while (v.find()) {
                // '' is MySQL's escape for a literal quote inside a string literal.
                values.add(v.group(1).replace("''", "'"));
            }
            enumValues = List.copyOf(values);
        }
        return new ColumnDef(name, type, args, nullable, enumValues);
    }

    public boolean hasTable(String table) {
        return tables.containsKey(table.toLowerCase(Locale.ROOT));
    }

    public boolean hasColumn(String table, String column) {
        return column(table, column) != null;
    }

    /** The column's declaration, or null when the table or the column is absent. */
    public ColumnDef column(String table, String column) {
        Map<String, ColumnDef> columns = tables.get(table.toLowerCase(Locale.ROOT));
        return columns == null ? null : columns.get(column.toLowerCase(Locale.ROOT));
    }

    public Set<String> columnsOf(String table) {
        Map<String, ColumnDef> columns = tables.get(table.toLowerCase(Locale.ROOT));
        return columns == null ? Set.of() : new LinkedHashSet<>(columns.keySet());
    }

    public Set<String> tableNames() {
        return tables.keySet();
    }

    public int tableCount() {
        return tables.size();
    }
}
