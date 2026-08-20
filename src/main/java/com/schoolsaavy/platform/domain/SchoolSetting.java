package com.schoolsaavy.platform.domain;

import com.schoolsaavy.common.persistence.BaseEntity;
import com.schoolsaavy.identity.domain.School;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * {@code school_settings} — a per-school key/value store with a declared type.
 *
 * <p>An EAV table: {@code value} is always {@code TEXT} on disk, and {@link #type}
 * ({@code string} / {@code integer} / {@code boolean} / {@code float} / {@code json}
 * / {@code file_url}) says how to interpret it. {@code category} groups keys for
 * the settings UI ({@code general}, {@code admission}, {@code branding},
 * {@code academic}, …).
 *
 * <p>Unique on {@code (school_id, key)}, so a school holds at most one value per key.
 *
 * <p>The raw string is stored here; interpretation lives in
 * {@link com.schoolsaavy.platform.service.SettingValueCodec}, which reproduces
 * PHP's cast semantics — including the surprising ones.
 */
@Entity
@Table(name = "school_settings")
public class SchoolSetting extends BaseEntity {

    /** Values the {@code type} column takes across the codebase and seeders. */
    public static final String TYPE_STRING = "string";
    public static final String TYPE_INTEGER = "integer";
    public static final String TYPE_BOOLEAN = "boolean";
    public static final String TYPE_FLOAT = "float";
    public static final String TYPE_JSON = "json";
    public static final String TYPE_FILE_URL = "file_url";

    public static final String CATEGORY_GENERAL = "general";

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    private School school;

    /** {@code key} is reserved in MySQL, hence the back-ticked column name. */
    @Column(name = "`key`", nullable = false)
    private String key;

    /** Raw storage; always text on disk regardless of {@link #type}. */
    @Column(name = "value", columnDefinition = "text")
    private String value;

    @Column(name = "type", nullable = false)
    private String type = TYPE_STRING;

    @Column(name = "category", nullable = false)
    private String category = CATEGORY_GENERAL;

    @Column(name = "description")
    private String description;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    protected SchoolSetting() {
        // JPA
    }

    public SchoolSetting(School school, String key, String value, String type,
                         String category, String description) {
        this.school = school;
        this.key = key;
        this.value = value;
        this.type = type != null ? type : TYPE_STRING;
        this.category = category != null ? category : CATEGORY_GENERAL;
        this.description = description;
        this.active = true;
    }

    public School getSchool() { return school; }
    public void setSchool(School school) { this.school = school; }

    public String getKey() { return key; }
    public void setKey(String key) { this.key = key; }

    public String getValue() { return value; }
    public void setValue(String value) { this.value = value; }

    public String getType() { return type; }
    public void setType(String type) { this.type = type; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
}
