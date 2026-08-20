package com.schoolsaavy.platform.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.databind.JsonNode;
import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Converter;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.annotation.LastModifiedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * {@code admin_menus} — the admin dashboard's navigation tree.
 *
 * <p>The only entity in the schema with a <strong>client-supplied string primary
 * key</strong> ({@code $keyType = 'string'}, {@code $incrementing = false}); the ids
 * are stable slugs the frontend routes on, so it does not extend
 * {@link com.schoolsaavy.common.persistence.BaseEntity}, which assumes a generated
 * {@code Long}. Auditing is wired up manually for the same reason.
 *
 * <p>Global, not tenant-scoped: there is no {@code school_id}. Every school sees
 * the same menu structure.
 */
@Entity
@Table(name = "admin_menus")
@EntityListeners(AuditingEntityListener.class)
public class AdminMenu {

    /** {@code ENUM('GROUP','MENU','CATALOGUE')} — stored UPPERCASE, unlike every other enum here. */
    public enum Type {
        GROUP("GROUP"),
        MENU("MENU"),
        CATALOGUE("CATALOGUE");

        private final String value;

        Type(String value) {
            this.value = value;
        }

        @JsonValue
        public String getValue() {
            return value;
        }

        @JsonCreator
        public static Type fromValue(String value) {
            return parse(value).orElseThrow(() ->
                    new IllegalArgumentException("Unknown admin menu type: " + value));
        }

        public static Optional<Type> parse(String value) {
            if (value == null) {
                return Optional.empty();
            }
            return Arrays.stream(values())
                    .filter(t -> t.value.equalsIgnoreCase(value))
                    .findFirst();
        }
    }

    @Converter
    public static class TypeConverter implements AttributeConverter<Type, String> {
        @Override
        public String convertToDatabaseColumn(Type attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public Type convertToEntityAttribute(String dbData) {
            return Type.parse(dbData).orElse(null);
        }
    }

    /** Client-supplied slug, e.g. {@code "dashboard"}. Never generated. */
    @Id
    @Column(name = "id", nullable = false)
    private String id;

    /** A translation key such as {@code "sys.nav.dashboard"}, not display text. */
    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "code", nullable = false)
    private String code;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "parent_id")
    private AdminMenu parent;

    /**
     * Direct children, ordered by {@code sort_order} to match
     * {@code hasMany(...)->orderBy('sort_order')}.
     *
     * <p>Note this is <em>not</em> filtered by {@code is_active}: the source's
     * {@code allChildren} relation has no active scope, so inactive children appear
     * in the hierarchy while the {@code /children} endpoint filters them out. That
     * inconsistency is preserved — see {@code AdminMenuService}.
     */
    @OneToMany(mappedBy = "parent", fetch = FetchType.LAZY)
    @OrderBy("sortOrder ASC")
    private List<AdminMenu> children = new ArrayList<>();

    @Convert(converter = TypeConverter.class)
    @Column(name = "type", nullable = false)
    private Type type;

    @Column(name = "icon")
    private String icon;

    /** Frontend route path. */
    @Column(name = "path")
    private String path;

    /** Frontend component path. */
    @Column(name = "component")
    private String component;

    // Fully qualified: the nested `Type` enum above shadows this annotation
    @org.hibernate.annotations.Type(JsonType.class)
    @Column(name = "meta", columnDefinition = "json")
    private JsonNode meta;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder = 0;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @CreatedDate
    @Column(name = "created_at")
    private Instant createdAt;

    @LastModifiedDate
    @Column(name = "updated_at")
    private Instant updatedAt;

    public AdminMenu() {
        // JPA
    }

    public boolean hasChildren() {
        return children != null && !children.isEmpty();
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }

    public AdminMenu getParent() { return parent; }
    public void setParent(AdminMenu parent) { this.parent = parent; }

    public List<AdminMenu> getChildren() { return children; }

    public Type getType() { return type; }
    public void setType(Type type) { this.type = type; }

    public String getIcon() { return icon; }
    public void setIcon(String icon) { this.icon = icon; }

    public String getPath() { return path; }
    public void setPath(String path) { this.path = path; }

    public String getComponent() { return component; }
    public void setComponent(String component) { this.component = component; }

    public JsonNode getMeta() { return meta; }
    public void setMeta(JsonNode meta) { this.meta = meta; }

    public int getSortOrder() { return sortOrder; }
    public void setSortOrder(int sortOrder) { this.sortOrder = sortOrder; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }

    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }

    /** Identity is the assigned string id, which is stable from construction. */
    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof AdminMenu that)) {
            return false;
        }
        return id != null && Objects.equals(id, that.id);
    }

    @Override
    public int hashCode() {
        return AdminMenu.class.hashCode();
    }
}
