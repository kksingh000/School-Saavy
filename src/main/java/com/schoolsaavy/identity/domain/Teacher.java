package com.schoolsaavy.identity.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.schoolsaavy.common.persistence.EnumConverters;
import com.schoolsaavy.common.persistence.SoftDeletableEntity;
import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.Type;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/**
 * {@code teachers} — profile for {@link UserType#TEACHER}.
 *
 * <p>{@code date_of_birth} and {@code joining_date} are cast to {@code date} in
 * the Eloquent model but {@code TeacherResource} formats both explicitly with
 * {@code ->format('Y-m-d')}, so they serialize as bare dates rather than as
 * Carbon timestamps — hence {@link LocalDate} rather than {@code Instant}.
 */
@Entity
@Table(name = "teachers")
@SQLDelete(sql = "UPDATE teachers SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?")
@SQLRestriction("deleted_at IS NULL")
public class Teacher extends SoftDeletableEntity {

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    private School school;

    @Column(name = "employee_id", nullable = false, unique = true)
    private String employeeId;

    @Column(name = "phone", nullable = false)
    private String phone;

    @Column(name = "date_of_birth", nullable = false)
    private LocalDate dateOfBirth;

    @Column(name = "joining_date", nullable = false)
    private LocalDate joiningDate;

    @Convert(converter = EnumConverters.GenderConverter.class)
    @Column(name = "gender", nullable = false)
    private Gender gender;

    @Column(name = "qualification", nullable = false)
    private String qualification;

    @Column(name = "profile_photo")
    private String profilePhoto;

    @Column(name = "address", nullable = false, columnDefinition = "text")
    private String address;

    @Type(JsonType.class)
    @Column(name = "specializations", columnDefinition = "json")
    private JsonNode specializations;

    protected Teacher() {
        // JPA
    }

    /**
     * Reproduces the {@code years_of_experience} accessor, which
     * {@code TeacherResource} exposes.
     *
     * <p>Carbon's {@code diffInYears} truncates toward zero, which
     * {@link ChronoUnit#YEARS} also does.
     */
    public long getYearsOfExperience() {
        return joiningDate == null ? 0 : ChronoUnit.YEARS.between(joiningDate, LocalDate.now());
    }

    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }

    public School getSchool() { return school; }
    public void setSchool(School school) { this.school = school; }

    public String getEmployeeId() { return employeeId; }
    public void setEmployeeId(String employeeId) { this.employeeId = employeeId; }

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }

    public LocalDate getDateOfBirth() { return dateOfBirth; }
    public void setDateOfBirth(LocalDate dateOfBirth) { this.dateOfBirth = dateOfBirth; }

    public LocalDate getJoiningDate() { return joiningDate; }
    public void setJoiningDate(LocalDate joiningDate) { this.joiningDate = joiningDate; }

    public Gender getGender() { return gender; }
    public void setGender(Gender gender) { this.gender = gender; }

    public String getQualification() { return qualification; }
    public void setQualification(String qualification) { this.qualification = qualification; }

    public String getProfilePhoto() { return profilePhoto; }
    public void setProfilePhoto(String profilePhoto) { this.profilePhoto = profilePhoto; }

    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }

    public JsonNode getSpecializations() { return specializations; }
    public void setSpecializations(JsonNode specializations) { this.specializations = specializations; }
}
