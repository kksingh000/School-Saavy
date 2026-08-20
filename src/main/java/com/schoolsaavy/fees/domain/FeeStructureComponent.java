package com.schoolsaavy.fees.domain;

import com.schoolsaavy.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.math.BigDecimal;

/**
 * {@code fee_structure_components} — one charge within a fee structure.
 *
 * <h2>{@code amount} is an ANNUAL total</h2>
 * Regardless of {@link #frequency}, this value is what gets divided across the
 * period: a {@code Monthly} component priced 12,000 bills 1,000 a month. See
 * {@code InstallmentSchedule} and D-009.
 *
 * <h2>Two ways to name a component</h2>
 * Migration {@code 2025_09_09_000003} introduced {@link #masterComponent} and
 * relaxed {@link #componentName} from an ENUM to a nullable {@code VARCHAR}. A row
 * therefore either points at a master component (optionally overriding the label
 * via {@link #customName}) or carries a legacy free-text name. {@link #label()}
 * resolves whichever applies.
 */
@Entity
@Table(name = "fee_structure_components")
public class FeeStructureComponent extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "fee_structure_id", nullable = false)
    private FeeStructure feeStructure;

    /** Nullable — absent on rows predating the master catalogue. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "master_component_id")
    private MasterFeeComponent masterComponent;

    /** Legacy free-text name, used when there is no master component. */
    @Column(name = "component_name")
    private String componentName;

    /** Optional per-structure override of the master component's name. */
    @Column(name = "custom_name")
    private String customName;

    /** The ANNUAL amount — see the class javadoc. */
    @Column(name = "amount", nullable = false, precision = 10, scale = 2)
    private BigDecimal amount;

    @Convert(converter = FeeFrequency.FeeFrequencyConverter.class)
    @Column(name = "frequency", nullable = false)
    private FeeFrequency frequency;

    /**
     * Required components are attached to every student's plan automatically;
     * optional ones only when explicitly selected.
     */
    @Column(name = "is_required", nullable = false)
    private boolean required = true;

    public FeeStructureComponent() {
        // JPA
    }

    /** The name to display, preferring the override, then the master, then legacy. */
    public String label() {
        if (customName != null && !customName.isBlank()) {
            return customName;
        }
        if (masterComponent != null) {
            return masterComponent.getName();
        }
        return componentName;
    }

    public FeeStructure getFeeStructure() { return feeStructure; }
    public void setFeeStructure(FeeStructure feeStructure) { this.feeStructure = feeStructure; }

    public MasterFeeComponent getMasterComponent() { return masterComponent; }
    public void setMasterComponent(MasterFeeComponent masterComponent) { this.masterComponent = masterComponent; }

    public String getComponentName() { return componentName; }
    public void setComponentName(String componentName) { this.componentName = componentName; }

    public String getCustomName() { return customName; }
    public void setCustomName(String customName) { this.customName = customName; }

    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }

    public FeeFrequency getFrequency() { return frequency; }
    public void setFrequency(FeeFrequency frequency) { this.frequency = frequency; }

    public boolean isRequired() { return required; }
    public void setRequired(boolean required) { this.required = required; }
}
