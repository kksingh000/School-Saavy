package com.schoolsaavy.identity.domain;

import com.schoolsaavy.common.persistence.SoftDeletableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

/**
 * {@code schools} — the tenant root. Every school-scoped table carries a
 * {@code school_id} pointing here.
 *
 * <p>{@link #active} is load-bearing for authorization: the PHP
 * {@code CheckSchoolStatus} middleware rejects every request from a member of an
 * inactive school with 403 and {@code error_code: SCHOOL_DEACTIVATED}, and
 * {@code AuthService::login} refuses the login outright.
 */
@Entity
@Table(name = "schools")
@SQLDelete(sql = "UPDATE schools SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?")
@SQLRestriction("deleted_at IS NULL")
public class School extends SoftDeletableEntity {

    @Column(name = "name", nullable = false)
    private String name;

    @Column(name = "code", nullable = false, unique = true)
    private String code;

    @Column(name = "address", nullable = false)
    private String address;

    @Column(name = "phone", nullable = false)
    private String phone;

    @Column(name = "email", nullable = false, unique = true)
    private String email;

    @Column(name = "website")
    private String website;

    @Column(name = "logo")
    private String logo;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    /**
     * Public because schools are created by the super-admin service, outside this
     * package. No construction-time invariant: every field is set through a setter
     * and enforced by its column constraint.
     */
    public School() {
    }

    public String getName() { return name; }
    public void setName(String name) { this.name = name; }

    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }

    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }

    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }

    public String getWebsite() { return website; }
    public void setWebsite(String website) { this.website = website; }

    public String getLogo() { return logo; }
    public void setLogo(String logo) { this.logo = logo; }

    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
}
