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
 * {@code super_admins} — profile for platform administrators, who are not scoped
 * to any school.
 *
 * <p>The PHP {@code CheckSuperAdmin} middleware requires <em>both</em>
 * {@code user_type === 'super_admin'} <em>and</em> the existence of this row; a
 * user with the role but no profile is rejected with
 * {@code "Super admin profile not found."}. That two-part check is preserved.
 */
@Entity
@Table(name = "super_admins")
@SQLDelete(sql = "UPDATE super_admins SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?")
@SQLRestriction("deleted_at IS NULL")
public class SuperAdmin extends SoftDeletableEntity {

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "phone")
    private String phone;

    @Column(name = "profile_photo")
    private String profilePhoto;

    /** Mapped for data fidelity; never consulted for authorization. */
    @Type(JsonType.class)
    @Column(name = "permissions", columnDefinition = "json")
    private JsonNode permissions;

    protected SuperAdmin() {
        // JPA
    }

    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }

    public String getProfilePhoto() { return profilePhoto; }
    public void setProfilePhoto(String profilePhoto) { this.profilePhoto = profilePhoto; }

    public JsonNode getPermissions() { return permissions; }
    public void setPermissions(JsonNode permissions) { this.permissions = permissions; }
}
