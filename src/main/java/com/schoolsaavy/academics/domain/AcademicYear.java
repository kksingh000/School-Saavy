package com.schoolsaavy.academics.domain;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.databind.JsonNode;
import com.schoolsaavy.common.persistence.SoftDeletableEntity;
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
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.Type;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.Optional;

/**
 * {@code academic_years}.
 *
 * <p>Mapped in Module 1 because tenant resolution needs it:
 * {@code InjectSchoolData} resolves the current year for every authenticated
 * request via {@code AcademicYear::forSchool($id)->current()->active()->first()}.
 * Full CRUD and the promotion-period lifecycle arrive in Module 3.
 *
 * <p>Note that {@code is_current} and {@code status} are independent flags:
 * a year can be flagged current while its status is {@code promotion_period},
 * in which case the middleware's {@code ->current()->active()} chain finds
 * nothing and the request runs with a null academic year.
 */
@Entity
@Table(name = "academic_years")
@SQLDelete(sql = "UPDATE academic_years SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?")
@SQLRestriction("deleted_at IS NULL")
public class AcademicYear extends SoftDeletableEntity {

    /** {@code ENUM('upcoming','active','promotion_period','completed')}. */
    public enum Status {
        UPCOMING("upcoming"),
        ACTIVE("active"),
        PROMOTION_PERIOD("promotion_period"),
        COMPLETED("completed");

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
                    new IllegalArgumentException("Unknown academic year status: " + value));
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

    /** e.g. {@code "2025-26"}. Unique per school. */
    @Column(name = "year_label", nullable = false, length = 20)
    private String yearLabel;

    @Column(name = "display_name", nullable = false)
    private String displayName;

    @Column(name = "start_date", nullable = false)
    private LocalDate startDate;

    @Column(name = "end_date", nullable = false)
    private LocalDate endDate;

    @Column(name = "is_current", nullable = false)
    private boolean current = false;

    @Convert(converter = StatusConverter.class)
    @Column(name = "status", nullable = false)
    private Status status = Status.UPCOMING;

    @Column(name = "promotion_start_date")
    private LocalDate promotionStartDate;

    @Column(name = "promotion_end_date")
    private LocalDate promotionEndDate;

    @Type(JsonType.class)
    @Column(name = "settings", columnDefinition = "json")
    private JsonNode settings;

    /**
     * Public rather than protected: {@code AcademicYearService} assembles years
     * field-by-field, and there is no invariant to enforce at construction.
     */
    public AcademicYear() {
        // JPA
    }

    public School getSchool() { return school; }
    public void setSchool(School school) { this.school = school; }

    public String getYearLabel() { return yearLabel; }
    public void setYearLabel(String yearLabel) { this.yearLabel = yearLabel; }

    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }

    public LocalDate getStartDate() { return startDate; }
    public void setStartDate(LocalDate startDate) { this.startDate = startDate; }

    public LocalDate getEndDate() { return endDate; }
    public void setEndDate(LocalDate endDate) { this.endDate = endDate; }

    public boolean isCurrent() { return current; }
    public void setCurrent(boolean current) { this.current = current; }

    public Status getStatus() { return status; }
    public void setStatus(Status status) { this.status = status; }

    public LocalDate getPromotionStartDate() { return promotionStartDate; }
    public void setPromotionStartDate(LocalDate promotionStartDate) { this.promotionStartDate = promotionStartDate; }

    public LocalDate getPromotionEndDate() { return promotionEndDate; }
    public void setPromotionEndDate(LocalDate promotionEndDate) { this.promotionEndDate = promotionEndDate; }

    public JsonNode getSettings() { return settings; }
    public void setSettings(JsonNode settings) { this.settings = settings; }
}
