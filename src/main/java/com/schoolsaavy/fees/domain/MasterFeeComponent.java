package com.schoolsaavy.fees.domain;

import com.schoolsaavy.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;

/**
 * {@code master_fee_components} — the platform-wide catalogue of fee components
 * ("Tuition Fee", "Transport Fee", …) that schools draw on when building a
 * structure.
 *
 * <p><strong>Global, not tenant-scoped</strong>: there is no {@code school_id},
 * and {@code name} is globally unique. Added by migration
 * {@code 2025_09_09_000002}, after which {@code fee_structure_components} gained
 * a nullable FK to it — so structures may reference a master component or carry a
 * free-text {@code component_name} from before the change.
 *
 * <p>No soft deletes.
 */
@Entity
@Table(name = "master_fee_components")
public class MasterFeeComponent extends BaseEntity {

    @Column(name = "name", nullable = false, unique = true)
    private String name;

    @Column(name = "description")
    private String description;

    /** {@code academic}, {@code transport}, {@code library}, {@code sports} … */
    @Column(name = "category", nullable = false)
    private String category = "academic";

    /** Default requirement level, copied onto a structure component unless overridden. */
    @Column(name = "is_required", nullable = false)
    private boolean required = true;

    @Convert(converter = FeeFrequency.FeeFrequencyConverter.class)
    @Column(name = "default_frequency", nullable = false)
    private FeeFrequency defaultFrequency = FeeFrequency.MONTHLY;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    public MasterFeeComponent() {
        // JPA
    }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }

    public boolean isRequired() { return required; }
    public void setRequired(boolean required) { this.required = required; }

    public FeeFrequency getDefaultFrequency() { return defaultFrequency; }
    public void setDefaultFrequency(FeeFrequency defaultFrequency) { this.defaultFrequency = defaultFrequency; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
}
