package com.schoolsaavy.identity.domain;

import com.fasterxml.jackson.databind.JsonNode;
import com.schoolsaavy.common.persistence.SoftDeletableEntity;
import io.hypersistence.utils.hibernate.type.json.JsonType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;
import org.hibernate.annotations.Type;

/**
 * {@code school_admins} — profile for {@link UserType#SCHOOL_ADMIN}, binding a
 * user to exactly one school.
 *
 * <p>{@link #permissions} is a JSON column that <strong>no code path in the PHP
 * application ever reads</strong>. Authorization is role-string plus tenant scope
 * only; there is no permissions table in use. The column is mapped so the data
 * survives, but it grants nothing.
 */
@Entity
@Table(name = "school_admins")
@SQLDelete(sql = "UPDATE school_admins SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?")
@SQLRestriction("deleted_at IS NULL")
public class SchoolAdmin extends SoftDeletableEntity {

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "school_id", nullable = false)
    private School school;

    @Column(name = "phone", nullable = false)
    private String phone;

    @Column(name = "profile_photo")
    private String profilePhoto;

    @Type(JsonType.class)
    @Column(name = "permissions", columnDefinition = "json")
    private JsonNode permissions;

    protected SchoolAdmin() {
        // JPA
    }

    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }

    public School getSchool() { return school; }
    public void setSchool(School school) { this.school = school; }

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }

    public String getProfilePhoto() { return profilePhoto; }
    public void setProfilePhoto(String profilePhoto) { this.profilePhoto = profilePhoto; }

    public JsonNode getPermissions() { return permissions; }
    public void setPermissions(JsonNode permissions) { this.permissions = permissions; }
}
