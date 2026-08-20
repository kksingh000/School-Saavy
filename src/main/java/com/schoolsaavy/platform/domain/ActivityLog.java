package com.schoolsaavy.platform.domain;

import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.databind.JsonNode;
import com.schoolsaavy.common.persistence.BaseEntity;
import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Converter;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.Type;

import java.util.Arrays;
import java.util.Optional;

/**
 * {@code activity_logs} — the audit trail.
 *
 * <p>Written automatically by the {@code track.activity} middleware for every
 * successful state-changing request, and explicitly by services for
 * domain-specific events.
 *
 * <h2>Denormalised on purpose</h2>
 * {@link #userType} and {@link #userName} duplicate columns on {@code users}
 * because {@code user_id} is {@code ON DELETE SET NULL}: when a user is removed
 * the log must still say who acted. Foreign keys are therefore modelled as plain
 * ids rather than associations — resolving them would defeat the point and add a
 * join to every audit read.
 *
 * <p>{@code school_id} is nullable so pre-authentication events (and super-admin
 * actions, which are not school-scoped) can still be recorded.
 */
@Entity
@Table(name = "activity_logs")
public class ActivityLog extends BaseEntity {

    /** {@code ENUM('info','warning','error','critical')}, default {@code info}. */
    public enum Severity {
        INFO("info"),
        WARNING("warning"),
        ERROR("error"),
        CRITICAL("critical");

        private final String value;

        Severity(String value) {
            this.value = value;
        }

        @JsonValue
        public String getValue() {
            return value;
        }

        public static Optional<Severity> parse(String value) {
            if (value == null) {
                return Optional.empty();
            }
            return Arrays.stream(values())
                    .filter(s -> s.value.equalsIgnoreCase(value))
                    .findFirst();
        }
    }

    @Converter
    public static class SeverityConverter implements AttributeConverter<Severity, String> {
        @Override
        public String convertToDatabaseColumn(Severity attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public Severity convertToEntityAttribute(String dbData) {
            return Severity.parse(dbData).orElse(null);
        }
    }

    @Column(name = "school_id")
    private Long schoolId;

    /** Nullable: {@code ON DELETE SET NULL} when the user is removed. */
    @Column(name = "user_id")
    private Long userId;

    /** Cached so the entry survives the user's deletion. */
    @Column(name = "user_type")
    private String userType;

    /** Cached for the same reason. */
    @Column(name = "user_name")
    private String userName;

    /** {@code create}, {@code update}, {@code delete}, {@code login}, … */
    @Column(name = "action", nullable = false)
    private String action;

    /** Human-facing area, e.g. {@code "Students"}, derived from the URL path. */
    @Column(name = "module", nullable = false)
    private String module;

    @Column(name = "description", nullable = false)
    private String description;

    /** Polymorphic target, stored as the PHP model class name. */
    @Column(name = "subject_type")
    private String subjectType;

    @Column(name = "subject_id")
    private Long subjectId;

    @Type(JsonType.class)
    @Column(name = "properties", columnDefinition = "json")
    private JsonNode properties;

    @Column(name = "ip_address", length = 45)
    private String ipAddress;

    @Column(name = "user_agent", columnDefinition = "text")
    private String userAgent;

    @Convert(converter = SeverityConverter.class)
    @Column(name = "severity", nullable = false)
    private Severity severity = Severity.INFO;

    @Column(name = "response_time_ms")
    private Integer responseTimeMs;

    /**
     * Public rather than protected: this entity is a plain record with no
     * invariant to protect, and it is assembled field-by-field by
     * {@code ActivityLogFactory}.
     */
    public ActivityLog() {
        // JPA
    }

    public Long getSchoolId() { return schoolId; }
    public void setSchoolId(Long schoolId) { this.schoolId = schoolId; }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }

    public String getUserType() { return userType; }
    public void setUserType(String userType) { this.userType = userType; }

    public String getUserName() { return userName; }
    public void setUserName(String userName) { this.userName = userName; }

    public String getAction() { return action; }
    public void setAction(String action) { this.action = action; }

    public String getModule() { return module; }
    public void setModule(String module) { this.module = module; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getSubjectType() { return subjectType; }
    public void setSubjectType(String subjectType) { this.subjectType = subjectType; }

    public Long getSubjectId() { return subjectId; }
    public void setSubjectId(Long subjectId) { this.subjectId = subjectId; }

    public JsonNode getProperties() { return properties; }
    public void setProperties(JsonNode properties) { this.properties = properties; }

    public String getIpAddress() { return ipAddress; }
    public void setIpAddress(String ipAddress) { this.ipAddress = ipAddress; }

    public String getUserAgent() { return userAgent; }
    public void setUserAgent(String userAgent) { this.userAgent = userAgent; }

    public Severity getSeverity() { return severity; }
    public void setSeverity(Severity severity) { this.severity = severity; }

    public Integer getResponseTimeMs() { return responseTimeMs; }
    public void setResponseTimeMs(Integer responseTimeMs) { this.responseTimeMs = responseTimeMs; }
}
