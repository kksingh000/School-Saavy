package com.schoolsaavy.fees.domain;

import com.schoolsaavy.academics.domain.AcademicYear;
import com.schoolsaavy.academics.domain.ClassRoom;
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
 * {@code fee_structures} — the fee scheme for one class in one academic year.
 *
 * <p>Its components ({@link FeeStructureComponent}) carry the actual amounts.
 * Students are attached through {@link StudentFeePlan}, which is what turns a
 * structure into billable installments.
 *
 * <p>Note {@code academic_year_id} is {@code NOT NULL} here, unlike most tables
 * where it was retrofitted as nullable — this table was created after academic
 * years existed.
 */
@Entity
@Table(name = "fee_structures")
@SQLDelete(sql = "UPDATE fee_structures SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?")
@SQLRestriction("deleted_at IS NULL")
public class FeeStructure extends SoftDeletableEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    private School school;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "class_id", nullable = false)
    private ClassRoom classRoom;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "academic_year_id", nullable = false)
    private AcademicYear academicYear;

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "description", columnDefinition = "text")
    private String description;

    public FeeStructure() {
        // JPA
    }

    public School getSchool() { return school; }
    public void setSchool(School school) { this.school = school; }

    public ClassRoom getClassRoom() { return classRoom; }
    public void setClassRoom(ClassRoom classRoom) { this.classRoom = classRoom; }

    public AcademicYear getAcademicYear() { return academicYear; }
    public void setAcademicYear(AcademicYear academicYear) { this.academicYear = academicYear; }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
}
