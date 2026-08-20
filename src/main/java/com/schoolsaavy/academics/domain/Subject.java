package com.schoolsaavy.academics.domain;

import com.schoolsaavy.common.persistence.SoftDeletableEntity;
import com.schoolsaavy.identity.domain.School;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

/**
 * {@code subjects}.
 *
 * <p>Tenant-scoped by {@code school_id}, but note {@code code} carries a
 * <strong>global</strong> unique constraint rather than a per-school one — so two
 * schools cannot both use the code {@code "MATH"}. That is almost certainly
 * unintended in a multi-tenant schema, but changing it would require a migration
 * and could break existing data, so it is preserved and flagged.
 */
@Entity
@Table(name = "subjects")
@SQLDelete(sql = "UPDATE subjects SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?")
@SQLRestriction("deleted_at IS NULL")
public class Subject extends SoftDeletableEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    private School school;

    @Column(name = "name", nullable = false)
    private String name;

    /** Globally unique across all schools — see the class javadoc. */
    @Column(name = "code", nullable = false, unique = true)
    private String code;

    @Column(name = "description", columnDefinition = "text")
    private String description;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    public Subject() {
        // JPA
    }

    public School getSchool() { return school; }
    public void setSchool(School school) { this.school = school; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
}
