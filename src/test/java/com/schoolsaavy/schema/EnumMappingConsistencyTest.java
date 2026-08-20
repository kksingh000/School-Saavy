package com.schoolsaavy.schema;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Convert;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Checks that every Java enum mapped onto a MySQL {@code ENUM} column writes values
 * that column will accept, and reads back every value it may contain.
 *
 * <h2>Why this is worth a test of its own</h2>
 * The source's enum values are not Java identifiers — {@code 'Bank Transfer'},
 * {@code 'Present'}, {@code 'Half Day'} — so most of these fields go through a
 * hand-written {@link AttributeConverter} rather than
 * {@code @Enumerated(EnumType.STRING)}. A converter is ordinary code with an
 * ordinary opportunity to be wrong, and both directions fail badly:
 *
 * <ul>
 *   <li><b>Writing</b> a value outside the {@code ENUM} list: MySQL in strict mode
 *       rejects the row; in non-strict mode it silently stores the empty string.
 *       The source already has this bug — A61, {@code priority => 'medium'} against
 *       a {@code low|normal|high|urgent} column.</li>
 *   <li><b>Reading</b> a value the converter does not recognise: an exception on a
 *       row that was perfectly valid before the migration, which is the worst kind
 *       of regression because it only appears for data nobody thought to test.</li>
 * </ul>
 *
 * <p>So this asserts a genuine round trip against the real schema's value lists:
 * every Java constant must convert to something the column allows, and every value
 * the column allows must convert back to a Java constant.
 *
 * <p>This is checkable statically because a converter is just a function — it needs
 * no database, no session, and no persistence context to call.
 */
class EnumMappingConsistencyTest {

    /** Real newline: a literal %n inside a substituted argument is not expanded. */
    private static final String NL = System.lineSeparator() + "  ";

    private static SchemaSnapshot schema;
    private static List<EntityMappingScanner.EntityMapping> entities;

    @BeforeAll
    static void load() {
        schema = SchemaSnapshot.fromBaseline();
        entities = EntityMappingScanner.scan();
    }

    /** One enum-typed field paired with the {@code ENUM} column it maps to. */
    private record EnumMapping(Class<?> entity, Field field, String table,
                               SchemaSnapshot.ColumnDef column) {

        String where() {
            return entity.getSimpleName() + "." + field.getName()
                    + " → `" + table + "`.`" + column.name() + "`";
        }
    }

    private static List<EnumMapping> enumMappings() {
        List<EnumMapping> found = new ArrayList<>();

        for (var entity : entities) {
            for (var mapped : entity.columns()) {
                if (!mapped.member().getType().isEnum()) {
                    continue;
                }
                SchemaSnapshot.ColumnDef column = schema.column(entity.table(), mapped.name());

                if (column != null && "ENUM".equals(column.type())) {
                    found.add(new EnumMapping(entity.type(), mapped.member(),
                            entity.table(), column));
                }
            }
        }
        return found;
    }

    @Test
    @DisplayName("there are enum mappings to check")
    void mappingsExist() {
        // Guards against the whole class passing because a scanner change made
        // enumMappings() return nothing.
        assertThat(enumMappings())
                .as("enum fields mapped onto ENUM columns")
                .hasSizeGreaterThan(20);
    }

    /**
     * Every Java constant must be writable.
     *
     * <p>The direction that corrupts data rather than merely failing: MySQL outside
     * strict mode stores the empty string for a value not in the list.
     */
    @Test
    @DisplayName("every enum constant converts to a value the column accepts")
    void everyConstantIsWritable() {
        List<String> problems = new ArrayList<>();

        for (EnumMapping mapping : enumMappings()) {
            Object[] constants = mapping.field().getType().getEnumConstants();

            for (Object constant : constants) {
                String written = persistedValue(mapping.field(), (Enum<?>) constant);

                if (!mapping.column().enumValues().contains(written)) {
                    problems.add(String.format(
                            "%s writes '%s' for %s, but the column allows only %s",
                            mapping.where(), written, constant,
                            mapping.column().enumValues()));
                }
            }
        }

        assertThat(problems)
                .as("enum constants that the column would reject or blank out:%n  %s",
                        String.join(NL, problems))
                .isEmpty();
    }

    /**
     * Every value already in the column must be readable.
     *
     * <p>A row written by the PHP application must not throw when Java loads it.
     * This is the check that protects existing data rather than new writes.
     */
    @Test
    @DisplayName("every value the column allows converts back to a constant")
    void everySchemaValueIsReadable() {
        List<String> problems = new ArrayList<>();

        for (EnumMapping mapping : enumMappings()) {
            for (String value : mapping.column().enumValues()) {
                try {
                    Object read = readValue(mapping.field(), value);

                    if (read == null) {
                        problems.add(mapping.where() + " reads '" + value + "' as null");
                    }
                } catch (RuntimeException e) {
                    problems.add(mapping.where() + " cannot read '" + value + "': "
                            + e.getClass().getSimpleName()
                            + (e.getMessage() == null ? "" : " — " + e.getMessage()));
                }
            }
        }

        assertThat(problems)
                .as("existing rows the application would fail to load:%n  %s",
                        String.join(NL, problems))
                .isEmpty();
    }

    /**
     * The round trip must be stable.
     *
     * <p>A converter that reads {@code 'Bank Transfer'} as {@code BANK_TRANSFER} but
     * writes it back as {@code 'BankTransfer'} passes both checks above and still
     * rewrites the column the first time a row is saved.
     */
    @Test
    @DisplayName("reading a value and writing it back yields the same value")
    void roundTripIsStable() {
        List<String> problems = new ArrayList<>();

        for (EnumMapping mapping : enumMappings()) {
            for (String value : mapping.column().enumValues()) {
                Object read;
                try {
                    read = readValue(mapping.field(), value);
                } catch (RuntimeException e) {
                    continue;   // reported by everySchemaValueIsReadable
                }
                if (read == null) {
                    continue;
                }

                String written = persistedValue(mapping.field(), (Enum<?>) read);

                if (!value.equals(written)) {
                    problems.add(String.format("%s: '%s' reads as %s and writes back as '%s'",
                            mapping.where(), value, read, written));
                }
            }
        }

        assertThat(problems)
                .as("values that would be silently rewritten on save:%n  %s",
                        String.join(NL, problems))
                .isEmpty();
    }

    /**
     * Every enum field must persist through an explicit converter.
     *
     * <p>Two failure modes, one rule:
     *
     * <ul>
     *   <li>{@code @Enumerated} defaults to {@code ORDINAL} — the constant's
     *       <i>position</i>. Reordering the Java enum then silently rewrites the
     *       meaning of every stored row.</li>
     *   <li>{@code @Enumerated(EnumType.STRING)} stores {@code name()}, and in this
     *       schema {@code name()} is never what the column holds: the values are
     *       Laravel's {@code lower_snake_case} (or {@code 'IT Manager'}), not
     *       {@code IT_MANAGER}.</li>
     * </ul>
     *
     * <p>The second is the one that actually shipped — 24 fields across
     * Modules 7, 8 and 9 used {@code STRING} while the rest of the codebase used
     * converters. On an {@code ENUM} column MySQL rejects the write in strict mode
     * and blanks it otherwise; on the two {@code VARCHAR} columns
     * ({@code notifications.type}, {@code notifications.target_type}) nothing
     * objects at all and the row simply diverges from every PHP-written row beside
     * it. Hence a blanket rule rather than one that only fires on {@code ENUM}.
     */
    @Test
    @DisplayName("every enum field persists through an explicit converter")
    void everyEnumFieldHasAConverter() {
        List<String> problems = new ArrayList<>();

        for (var entity : entities) {
            for (var mapped : entity.columns()) {
                Field field = mapped.member();
                if (!field.getType().isEnum()) {
                    continue;
                }

                if (field.isAnnotationPresent(Convert.class)) {
                    continue;
                }

                Enumerated enumerated = field.getAnnotation(Enumerated.class);
                String how = enumerated == null
                        ? "neither @Convert nor @Enumerated — defaults to ORDINAL"
                        : "@Enumerated(" + enumerated.value() + ") — stores name(), "
                          + "not the column's value";

                problems.add(entity.type().getSimpleName() + "." + field.getName()
                        + " → `" + entity.table() + "`.`" + mapped.name() + "`: " + how);
            }
        }

        assertThat(problems)
                .as("enum fields that would not persist the schema's own values:%n  %s",
                        String.join(NL, problems))
                .isEmpty();
    }

    /**
     * A Java enum need not cover every value the column allows, but the gap should
     * be deliberate.
     *
     * <p>The source declares several values nothing ever writes — A45's
     * {@code transferred}/{@code graduated}/{@code withdrawn}, A42's
     * {@code expired}. Those are still legal in the column, so the mapping must be
     * able to read them; this reports the reverse, constants with no column value,
     * which would mean the Java side invented a state.
     */
    @Test
    @DisplayName("no Java constant exists that the schema has never heard of")
    void noInventedStates() {
        Set<String> reported = new LinkedHashSet<>();

        for (EnumMapping mapping : enumMappings()) {
            for (Object constant : mapping.field().getType().getEnumConstants()) {
                String written = persistedValue(mapping.field(), (Enum<?>) constant);

                if (!mapping.column().enumValues().contains(written)) {
                    reported.add(mapping.field().getType().getSimpleName() + "." + constant);
                }
            }
        }

        // Same underlying condition as everyConstantIsWritable, reported per enum
        // type rather than per field, so a converter shared by several entities does
        // not produce the same finding four times.
        assertThat(reported)
                .as("constants with no corresponding value in any mapped column: %s", reported)
                .isEmpty();
    }

    // -------------------------------------------------------------------------

    /** What the field's mapping would store for this constant. */
    private static String persistedValue(Field field, Enum<?> constant) {
        AttributeConverter<Object, Object> converter = converterFor(field);

        if (converter != null) {
            Object stored = converter.convertToDatabaseColumn(constant);
            return stored == null ? null : stored.toString();
        }
        // Verified by noOrdinalMappings: anything without a converter is
        // @Enumerated(STRING), which stores name().
        return constant.name();
    }

    /** What the field's mapping would produce for a value read from the column. */
    private static Object readValue(Field field, String stored) {
        AttributeConverter<Object, Object> converter = converterFor(field);

        if (converter != null) {
            return converter.convertToEntityAttribute(stored);
        }
        @SuppressWarnings({"unchecked", "rawtypes"})
        Object constant = Enum.valueOf((Class<? extends Enum>) field.getType(), stored);
        return constant;
    }

    /** The converter declared by {@code @Convert}, instantiated; null if there is none. */
    @SuppressWarnings("unchecked")
    private static AttributeConverter<Object, Object> converterFor(Field field) {
        Convert convert = field.getAnnotation(Convert.class);

        if (convert == null || convert.converter() == void.class) {
            return null;
        }
        try {
            var constructor = convert.converter().getDeclaredConstructor();
            constructor.setAccessible(true);
            return (AttributeConverter<Object, Object>) constructor.newInstance();
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(
                    "Converter " + convert.converter().getName() + " could not be instantiated. "
                            + "Hibernate needs a no-arg constructor too.", e);
        }
    }
}
