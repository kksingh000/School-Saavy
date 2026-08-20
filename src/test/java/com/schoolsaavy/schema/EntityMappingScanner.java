package com.schoolsaavy.schema;

import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.Transient;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.core.type.filter.AnnotationTypeFilter;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Finds every {@code @Entity} class and works out which table and columns it maps
 * to.
 *
 * <p>Reflection rather than Hibernate's metamodel, because building the metamodel
 * needs a {@code SessionFactory}, which needs a database — the thing that is not
 * available. The mapping rules reimplemented here are the small subset the
 * codebase actually uses.
 */
public final class EntityMappingScanner {

    private static final String BASE_PACKAGE = "com.schoolsaavy";

    private EntityMappingScanner() {
    }

    /** One entity's mapping: the table it targets and the columns it names. */
    public record EntityMapping(Class<?> type, String table, List<MappedColumn> columns) {
    }

    /**
     * One mapped column.
     *
     * @param field         the field's name, so a failure can name where to look
     * @param declaringClass where the field is declared — often a mapped superclass
     * @param member        the field itself, for checks that need its annotations
     *                      (enum converters, nullability) rather than just its name
     */
    public record MappedColumn(String name, String field, Class<?> declaringClass,
                               Field member) {
    }

    /** Every {@code @Entity} class under {@code com.schoolsaavy}. */
    public static List<EntityMapping> scan() {
        var scanner = new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Entity.class));

        List<EntityMapping> mappings = new ArrayList<>();

        for (BeanDefinition definition : scanner.findCandidateComponents(BASE_PACKAGE)) {
            Class<?> type;
            try {
                type = Class.forName(definition.getBeanClassName());
            } catch (ClassNotFoundException e) {
                throw new IllegalStateException("Scanned entity could not be loaded", e);
            }
            mappings.add(new EntityMapping(type, tableOf(type), columnsOf(type)));
        }

        mappings.sort(java.util.Comparator.comparing(m -> m.type().getName()));
        return mappings;
    }

    /**
     * The table an entity maps to.
     *
     * <p>{@code @Table(name=…)} when present. Every entity in this codebase declares
     * one explicitly, so the fallback — the class name in snake_case — should never
     * fire; it is here so a newly added entity that forgets {@code @Table} produces
     * a comprehensible failure rather than a null.
     */
    private static String tableOf(Class<?> type) {
        Table table = type.getAnnotation(Table.class);
        if (table != null && !table.name().isBlank()) {
            return unquote(table.name());
        }
        return toSnakeCase(type.getSimpleName());
    }

    /**
     * Every column the entity names, including those inherited from its mapped
     * superclasses.
     *
     * <p>Walks the hierarchy so {@code id}, {@code created_at}, {@code updated_at}
     * and {@code deleted_at} on {@code BaseEntity} / {@code SoftDeletableEntity} are
     * checked too — a base class naming a column no table has would break every
     * entity at once.
     */
    private static List<MappedColumn> columnsOf(Class<?> type) {
        Map<String, MappedColumn> columns = new LinkedHashMap<>();

        for (Class<?> current = type; current != null && current != Object.class;
             current = current.getSuperclass()) {

            for (Field field : current.getDeclaredFields()) {
                if (isNotPersistent(field)) {
                    continue;
                }
                String name = columnNameOf(field);
                if (name != null) {
                    // putIfAbsent: a subclass overriding a superclass field keeps
                    // the subclass's mapping, which is what JPA does.
                    columns.putIfAbsent(name.toLowerCase(Locale.ROOT),
                            new MappedColumn(name, field.getName(), current, field));
                }
            }
        }
        return List.copyOf(columns.values());
    }

    private static boolean isNotPersistent(Field field) {
        return field.isAnnotationPresent(Transient.class)
                || Modifier.isStatic(field.getModifiers())
                || Modifier.isTransient(field.getModifiers())
                || field.isSynthetic()
                // The inverse side of an association owns no column.
                || field.isAnnotationPresent(OneToMany.class)
                || field.isAnnotationPresent(ManyToMany.class)
                || field.isAnnotationPresent(Embedded.class)
                || isInverseOneToOne(field);
    }

    /** A {@code @OneToOne(mappedBy=…)} is the inverse side and owns no column. */
    private static boolean isInverseOneToOne(Field field) {
        OneToOne oneToOne = field.getAnnotation(OneToOne.class);
        return oneToOne != null && !oneToOne.mappedBy().isBlank();
    }

    /**
     * The column a field maps to.
     *
     * <p>{@code @JoinColumn} for an association, {@code @Column} otherwise, falling
     * back to Spring Boot's default naming strategy — camelCase to snake_case, with
     * {@code _id} appended for an unannotated association.
     */
    private static String columnNameOf(Field field) {
        JoinColumn joinColumn = field.getAnnotation(JoinColumn.class);
        if (joinColumn != null && !joinColumn.name().isBlank()) {
            return unquote(joinColumn.name());
        }

        Column column = field.getAnnotation(Column.class);
        if (column != null && !column.name().isBlank()) {
            return unquote(column.name());
        }

        boolean isAssociation = field.isAnnotationPresent(ManyToOne.class)
                || field.isAnnotationPresent(OneToOne.class);

        return isAssociation
                ? toSnakeCase(field.getName()) + "_id"
                : toSnakeCase(field.getName());
    }

    /**
     * Strips the quoting a reserved word needs.
     *
     * <p>{@code SchoolSetting} maps {@code @Column(name = "`key`")} because
     * {@code KEY} is reserved in MySQL and an unquoted reference is a syntax error.
     * The quotes are dialect syntax, not part of the name, so they come off before
     * the name is compared with the schema.
     */
    private static String unquote(String name) {
        String trimmed = name.trim();

        if (trimmed.length() >= 2) {
            char first = trimmed.charAt(0);
            char last = trimmed.charAt(trimmed.length() - 1);

            boolean quoted = (first == '`' && last == '`')
                    || (first == '"' && last == '"')
                    || (first == '[' && last == ']');

            if (quoted) {
                return trimmed.substring(1, trimmed.length() - 1);
            }
        }
        return trimmed;
    }

    /**
     * Spring Boot's {@code CamelCaseToUnderscoresNamingStrategy}, for the fields
     * that rely on it.
     */
    static String toSnakeCase(String name) {
        StringBuilder out = new StringBuilder(name.length() + 4);

        for (int i = 0; i < name.length(); i++) {
            char c = name.charAt(i);
            if (Character.isUpperCase(c) && i > 0) {
                out.append('_');
            }
            out.append(Character.toLowerCase(c));
        }
        return out.toString();
    }
}
