package com.schoolsaavy.promotion.domain;

import com.schoolsaavy.academics.domain.ClassRoom;
import com.schoolsaavy.common.persistence.BaseEntity;
import com.schoolsaavy.identity.domain.School;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * {@code class_promotion_mappings} — which class a class promotes into.
 *
 * <p>Unique on {@code (school_id, from_class_id, to_class_id)}, which permits
 * <b>several destinations for one source class</b>: Class 5 may map to both 6-A
 * and 6-B. {@code promotion_order} then decides which is preferred, and a batch's
 * {@code target_class_ids} can override the choice entirely.
 *
 * <p>Note the unique key does <em>not</em> stop two active mappings from the same
 * source, so "the" destination for a class is not well defined by the schema
 * alone — the order column is what disambiguates, and it defaults to 1 for every
 * row (A48).
 */
@Entity
@Table(name = "class_promotion_mappings")
public class ClassPromotionMapping extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    private School school;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "from_class_id", nullable = false)
    private ClassRoom fromClass;

    /** {@code NOT NULL} here, unlike the nullable target on the criteria row. */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "to_class_id", nullable = false)
    private ClassRoom toClass;

    /** Lower comes first when a class has several destinations. */
    @Column(name = "promotion_order", nullable = false)
    private int promotionOrder = 1;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Column(name = "mapping_name")
    private String mappingName;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    public ClassPromotionMapping() {
    }

    public School getSchool() { return school; }

    public void setSchool(School school) { this.school = school; }

    public ClassRoom getFromClass() { return fromClass; }

    public void setFromClass(ClassRoom fromClass) { this.fromClass = fromClass; }

    public ClassRoom getToClass() { return toClass; }

    public void setToClass(ClassRoom toClass) { this.toClass = toClass; }

    public int getPromotionOrder() { return promotionOrder; }

    public void setPromotionOrder(int promotionOrder) { this.promotionOrder = promotionOrder; }

    public boolean isActive() { return active; }

    public void setActive(boolean active) { this.active = active; }

    public String getMappingName() { return mappingName; }

    public void setMappingName(String mappingName) { this.mappingName = mappingName; }

    public String getDescription() { return description; }

    public void setDescription(String description) { this.description = description; }
}
