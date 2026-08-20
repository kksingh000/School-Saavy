package com.schoolsaavy.assessment.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.schoolsaavy.common.persistence.BaseEntity;
import com.schoolsaavy.identity.domain.School;
import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.Type;

/**
 * {@code assessment_types} — a school's own categories of assessment
 * ("Unit Test", "Formative Assessment", "Mid-term", …).
 *
 * <p>Deliberately school-defined rather than a fixed enum: the schema lets each
 * school name its own types and set their weighting. Unique on
 * {@code (school_id, name)}.
 *
 * <p>{@link #gradebookComponent} decides whether the type feeds the final grade.
 * A school can therefore record diagnostic assessments that are visible but do
 * not count.
 *
 * <p>No soft deletes on this table.
 */
@Entity
@Table(name = "assessment_types")
public class AssessmentType extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    private School school;

    /** Short code the school uses, e.g. {@code "UT"}. Unique within the school. */
    @Column(name = "name", nullable = false)
    private String name;

    /** Human-facing label, e.g. {@code "Unit Test"}. */
    @Column(name = "display_name", nullable = false)
    private String displayName;

    @Column(name = "description", columnDefinition = "text")
    private String description;

    /**
     * Free text, not an enum: {@code monthly}, {@code quarterly}, {@code custom} …
     * The schema declares it {@code VARCHAR}, so no value is rejected.
     */
    @Column(name = "frequency", nullable = false)
    private String frequency;

    /** Percentage contribution to the final grade. Not constrained to sum to 100. */
    @Column(name = "weightage_percentage", nullable = false)
    private int weightagePercentage = 0;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder = 0;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    /** Whether this type contributes to the final grade. */
    @Column(name = "is_gradebook_component", nullable = false)
    private boolean gradebookComponent = true;

    @Type(JsonType.class)
    @Column(name = "settings", columnDefinition = "json")
    private JsonNode settings;

    public AssessmentType() {
        // JPA
    }

    public School getSchool() { return school; }
    public void setSchool(School school) { this.school = school; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getFrequency() { return frequency; }
    public void setFrequency(String frequency) { this.frequency = frequency; }

    public int getWeightagePercentage() { return weightagePercentage; }
    public void setWeightagePercentage(int weightagePercentage) {
        this.weightagePercentage = weightagePercentage;
    }

    public int getSortOrder() { return sortOrder; }
    public void setSortOrder(int sortOrder) { this.sortOrder = sortOrder; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }

    public boolean isGradebookComponent() { return gradebookComponent; }
    public void setGradebookComponent(boolean gradebookComponent) {
        this.gradebookComponent = gradebookComponent;
    }

    public JsonNode getSettings() { return settings; }
    public void setSettings(JsonNode settings) { this.settings = settings; }
}
