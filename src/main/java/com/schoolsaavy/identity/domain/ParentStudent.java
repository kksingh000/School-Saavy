package com.schoolsaavy.identity.domain;

import com.schoolsaavy.common.persistence.BaseEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

/**
 * {@code parent_student} — the guardian link.
 *
 * <p>Modelled as an entity rather than a plain {@code @ManyToMany} join table
 * because it carries its own payload ({@code relationship}, {@code is_primary})
 * and a surrogate {@code id}. Eloquent surfaces these via
 * {@code ->withPivot(['relationship', 'is_primary'])}, and
 * {@code ParentStudentController} exposes CRUD over the link itself.
 *
 * <p>Note the schema has <strong>no unique constraint</strong> on
 * {@code (parent_id, student_id)}, so duplicate links are possible; nor is
 * {@code is_primary} constrained to one row per student. Both are preserved
 * as-is rather than tightened.
 */
@Entity
@Table(name = "parent_student")
public class ParentStudent extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "parent_id", nullable = false)
    private ParentProfile parent;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "student_id", nullable = false)
    private Student student;

    /** Per-child label (father / mother / guardian), independent of the parent's own. */
    @Column(name = "relationship", nullable = false)
    private String relationship;

    @Column(name = "is_primary", nullable = false)
    private boolean primary = false;

    /** Public: guardian links are created by the bulk importer, outside this package. */
    public ParentStudent() {
        // JPA
    }

    public ParentProfile getParent() { return parent; }
    public void setParent(ParentProfile parent) { this.parent = parent; }

    public Student getStudent() { return student; }
    public void setStudent(Student student) { this.student = student; }

    public String getRelationship() { return relationship; }
    public void setRelationship(String relationship) { this.relationship = relationship; }

    public boolean isPrimary() { return primary; }
    public void setPrimary(boolean primary) { this.primary = primary; }
}
