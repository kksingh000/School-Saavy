package com.schoolsaavy.platform.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.schoolsaavy.common.persistence.BaseEntity;
import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.Type;

import java.math.BigDecimal;

/**
 * {@code modules} — the catalogue of purchasable features.
 *
 * <p>Global, not tenant-scoped: a module is defined once for the platform and
 * granted to individual schools through {@link SchoolModule}. Together they form
 * the feature-flag and billing model — {@code BaseController::checkModuleAccess()}
 * gates functionality on an <em>active</em> grant for the caller's school.
 *
 * <p>No soft deletes on this table.
 */
@Entity
@Table(name = "modules")
public class Module extends BaseEntity {

    @Column(name = "name", nullable = false)
    private String name;

    /** Stable identifier used by {@code checkModuleAccess($moduleSlug)}. */
    @Column(name = "slug", nullable = false, unique = true)
    private String slug;

    @Column(name = "description", nullable = false, columnDefinition = "text")
    private String description;

    @Column(name = "monthly_price", nullable = false, precision = 8, scale = 2)
    private BigDecimal monthlyPrice = BigDecimal.ZERO;

    @Column(name = "yearly_price", nullable = false, precision = 8, scale = 2)
    private BigDecimal yearlyPrice = BigDecimal.ZERO;

    @Type(JsonType.class)
    @Column(name = "features", columnDefinition = "json")
    private JsonNode features;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Column(name = "sort_order", nullable = false)
    private int sortOrder = 0;

    protected Module() {
        // JPA
    }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getSlug() { return slug; }
    public void setSlug(String slug) { this.slug = slug; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public BigDecimal getMonthlyPrice() { return monthlyPrice; }
    public void setMonthlyPrice(BigDecimal monthlyPrice) { this.monthlyPrice = monthlyPrice; }

    public BigDecimal getYearlyPrice() { return yearlyPrice; }
    public void setYearlyPrice(BigDecimal yearlyPrice) { this.yearlyPrice = yearlyPrice; }

    public JsonNode getFeatures() { return features; }
    public void setFeatures(JsonNode features) { this.features = features; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }

    public int getSortOrder() { return sortOrder; }
    public void setSortOrder(int sortOrder) { this.sortOrder = sortOrder; }
}
