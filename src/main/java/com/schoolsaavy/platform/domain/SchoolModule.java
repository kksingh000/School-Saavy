package com.schoolsaavy.platform.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.databind.JsonNode;
import com.schoolsaavy.common.persistence.BaseEntity;
import com.schoolsaavy.identity.domain.School;
import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Converter;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.Type;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Optional;

/**
 * {@code school_modules} — a school's grant of a {@link Module}.
 *
 * <p>Modelled as an entity rather than a plain {@code @ManyToMany} join because it
 * carries subscription state ({@code status}, {@code activated_at},
 * {@code expires_at}, per-school {@code settings}). Eloquent exposes these as
 * pivot attributes via {@code ->withPivot([...])}.
 *
 * <h2>Expiry is not enforced</h2>
 * {@code checkModuleAccess()} tests {@code wherePivot('status', 'active')} only —
 * it never compares {@code expires_at} to the current date. A grant whose
 * {@code expires_at} has passed therefore <strong>keeps working</strong> until
 * something explicitly flips {@code status} to {@code expired}, and no scheduled
 * job does that. Preserved: adding the date check would revoke access for any
 * school with a lapsed subscription, which is a billing decision rather than a
 * migration one. Flagged as an open item.
 */
@Entity
@Table(name = "school_modules")
public class SchoolModule extends BaseEntity {

    /** {@code ENUM('active','inactive','expired','trial')}, default {@code trial}. */
    public enum Status {
        ACTIVE("active"),
        INACTIVE("inactive"),
        EXPIRED("expired"),
        TRIAL("trial");

        private final String value;

        Status(String value) {
            this.value = value;
        }

        @JsonValue
        public String getValue() {
            return value;
        }

        @JsonCreator
        public static Status fromValue(String value) {
            return parse(value).orElseThrow(() ->
                    new IllegalArgumentException("Unknown school module status: " + value));
        }

        public static Optional<Status> parse(String value) {
            if (value == null) {
                return Optional.empty();
            }
            return Arrays.stream(values())
                    .filter(s -> s.value.equalsIgnoreCase(value))
                    .findFirst();
        }
    }

    @Converter
    public static class StatusConverter implements AttributeConverter<Status, String> {
        @Override
        public String convertToDatabaseColumn(Status attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public Status convertToEntityAttribute(String dbData) {
            return Status.parse(dbData).orElse(null);
        }
    }

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    private School school;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "module_id", nullable = false)
    private Module module;

    @Column(name = "activated_at", nullable = false)
    private LocalDate activatedAt;

    /** Recorded but never enforced — see the class javadoc. */
    @Column(name = "expires_at")
    private LocalDate expiresAt;

    @Convert(converter = StatusConverter.class)
    @Column(name = "status", nullable = false)
    private Status status = Status.TRIAL;

    @Type(JsonType.class)
    @Column(name = "settings", columnDefinition = "json")
    private JsonNode settings;

    /**
     * Public rather than protected: {@code ModuleService} builds grants
     * field-by-field when activating, and there is no invariant to protect at
     * construction time.
     */
    public SchoolModule() {
        // JPA
    }

    /**
     * Whether this grant currently permits access.
     *
     * <p>Deliberately status-only, matching {@code checkModuleAccess()}. Use
     * {@link #isPastExpiry(LocalDate)} to reason about the date separately.
     */
    public boolean grantsAccess() {
        return status == Status.ACTIVE;
    }

    /** Whether the subscription date has lapsed, regardless of {@link #status}. */
    public boolean isPastExpiry(LocalDate on) {
        return expiresAt != null && expiresAt.isBefore(on);
    }

    public School getSchool() { return school; }
    public void setSchool(School school) { this.school = school; }

    public Module getModule() { return module; }
    public void setModule(Module module) { this.module = module; }

    public LocalDate getActivatedAt() { return activatedAt; }
    public void setActivatedAt(LocalDate activatedAt) { this.activatedAt = activatedAt; }

    public LocalDate getExpiresAt() { return expiresAt; }
    public void setExpiresAt(LocalDate expiresAt) { this.expiresAt = expiresAt; }

    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }

    public JsonNode getSettings() { return settings; }
    public void setSettings(JsonNode settings) { this.settings = settings; }
}
