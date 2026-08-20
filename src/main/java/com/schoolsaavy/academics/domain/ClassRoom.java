package com.schoolsaavy.academics.domain;

import com.schoolsaavy.common.persistence.SoftDeletableEntity;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.domain.Teacher;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

/**
 * {@code classes} — a class/section within a school.
 *
 * <p>Named {@code ClassRoom} rather than {@code Class} because {@code Class} is
 * {@code java.lang.Class}; the PHP model has the same problem and is likewise
 * called {@code ClassRoom} with an explicit {@code $table = 'classes'}.
 *
 * <p>Unique on {@code (school_id, name, section)}, so "10" + "A" can exist once
 * per school. Note {@code section} is nullable and MySQL treats NULLs as distinct
 * in a unique index — so multiple rows with the same name and a NULL section are
 * possible, which the source does not guard against.
 */
@Entity
@Table(name = "classes")
@SQLDelete(sql = "UPDATE classes SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?")
@SQLRestriction("deleted_at IS NULL")
public class ClassRoom extends SoftDeletableEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    private School school;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "section")
    private String section;

    /** 1–12. Drives promotion ordering and grade-level reporting. */
    @Column(name = "grade_level", nullable = false)
    private int gradeLevel;

    @Column(name = "capacity", nullable = false)
    private int capacity = 30;

    /** The form teacher. Nullable; {@code ON DELETE} is unset, so restrict applies. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "class_teacher_id")
    private Teacher classTeacher;

    @Column(name = "description", columnDefinition = "text")
    private String description;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    /**
     * Default promotion target — a self-reference added by migration
     * {@code 2025_08_24_103521}.
     *
     * <p>Overlaps with the {@code class_promotion_mappings} table and with
     * {@code promotion_criteria.to_class_id}; the promotion engine (Module 9)
     * consults all three. Mapped here for completeness.
     */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "promotes_to_class_id")
    private ClassRoom promotesToClass;

    public ClassRoom() {
        // JPA
    }

    /** {@code "10 A"}, or just {@code "10"} when the class has no section. */
    public String getDisplayName() {
        return section == null || section.isBlank() ? name : name + " " + section;
    }

    public School getSchool() { return school; }
    public void setSchool(School school) { this.school = school; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getSection() { return section; }
    public void setSection(String section) { this.section = section; }

    public int getGradeLevel() { return gradeLevel; }
    public void setGradeLevel(int gradeLevel) { this.gradeLevel = gradeLevel; }

    public int getCapacity() { return capacity; }
    public void setCapacity(int capacity) { this.capacity = capacity; }

    public Teacher getClassTeacher() { return classTeacher; }
    public void setClassTeacher(Teacher classTeacher) { this.classTeacher = classTeacher; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }

    public ClassRoom getPromotesToClass() { return promotesToClass; }
    public void setPromotesToClass(ClassRoom promotesToClass) { this.promotesToClass = promotesToClass; }
}
