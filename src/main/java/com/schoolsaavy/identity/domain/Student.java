package com.schoolsaavy.identity.domain;

import com.schoolsaavy.common.persistence.EnumConverters;
import com.schoolsaavy.common.persistence.SoftDeletableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

import java.time.LocalDate;

/**
 * {@code students}.
 *
 * <p>Two structural quirks, both preserved:
 * <ul>
 *   <li><strong>No {@code user_id}.</strong> A student is a record, not an
 *       account — they cannot log in. {@code UserType.STUDENT} exists in the enum
 *       but is unusable (A13 / D-018).</li>
 *   <li><strong>No {@code roll_number}.</strong> Migration
 *       {@code 2025_08_20_175619} dropped it; the roll number is now per-enrolment
 *       and lives on {@code class_student}, since a student's number changes when
 *       they change class. {@code StudentResource} reads it off the pivot.</li>
 * </ul>
 *
 * <p>Unlike parents, students <em>do</em> carry {@code school_id} directly, which
 * is why a parent's tenant is resolved through their first child.
 */
@Entity
@Table(name = "students")
@SQLDelete(sql = "UPDATE students SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?")
@SQLRestriction("deleted_at IS NULL")
public class Student extends SoftDeletableEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    private School school;

    /** The admin who created the record; nullable for rows predating the column. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "created_by")
    private User createdBy;

    @Column(name = "admission_number", nullable = false, unique = true)
    private String admissionNumber;

    @Column(name = "first_name", nullable = false)
    private String firstName;

    @Column(name = "last_name", nullable = false)
    private String lastName;

    @Column(name = "date_of_birth", nullable = false)
    private LocalDate dateOfBirth;

    @Convert(converter = EnumConverters.GenderConverter.class)
    @Column(name = "gender", nullable = false)
    private Gender gender;

    @Column(name = "admission_date", nullable = false)
    private LocalDate admissionDate;

    @Column(name = "blood_group")
    private String bloodGroup;

    @Column(name = "profile_photo")
    private String profilePhoto;

    @Column(name = "address", nullable = false, columnDefinition = "text")
    private String address;

    @Column(name = "phone")
    private String phone;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    /**
     * Public because students are constructed outside this package — by the bulk
     * importer, among others. There is no construction-time invariant to protect:
     * every required field is set through a setter and enforced by its column
     * constraint.
     */
    public Student() {
    }

    public String getFullName() {
        return firstName + " " + lastName;
    }

    public School getSchool() { return school; }
    public void setSchool(School school) { this.school = school; }

    public User getCreatedBy() { return createdBy; }
    public void setCreatedBy(User createdBy) { this.createdBy = createdBy; }

    public String getAdmissionNumber() { return admissionNumber; }
    public void setAdmissionNumber(String admissionNumber) { this.admissionNumber = admissionNumber; }

    public String getFirstName() { return firstName; }
    public void setFirstName(String firstName) { this.firstName = firstName; }

    public String getLastName() { return lastName; }
    public void setLastName(String lastName) { this.lastName = lastName; }

    public LocalDate getDateOfBirth() { return dateOfBirth; }
    public void setDateOfBirth(LocalDate dateOfBirth) { this.dateOfBirth = dateOfBirth; }

    public Gender getGender() { return gender; }
    public void setGender(Gender gender) { this.gender = gender; }

    public LocalDate getAdmissionDate() { return admissionDate; }
    public void setAdmissionDate(LocalDate admissionDate) { this.admissionDate = admissionDate; }

    public String getBloodGroup() { return bloodGroup; }
    public void setBloodGroup(String bloodGroup) { this.bloodGroup = bloodGroup; }

    public String getProfilePhoto() { return profilePhoto; }
    public void setProfilePhoto(String profilePhoto) { this.profilePhoto = profilePhoto; }

    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
}
