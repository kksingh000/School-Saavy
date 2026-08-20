package com.schoolsaavy.identity.domain;

import com.schoolsaavy.common.persistence.EnumConverters;
import com.schoolsaavy.common.persistence.SoftDeletableEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.SQLDelete;
import org.hibernate.annotations.SQLRestriction;

import java.util.ArrayList;
import java.util.List;

/**
 * {@code parents} — profile for {@link UserType#PARENT}.
 *
 * <p>Named {@code ParentProfile} rather than {@code Parent} because
 * {@code java.lang} has no {@code Parent} but Spring, JavaFX and several other
 * common imports do; the PHP model has the same problem and is called
 * {@code Parents} with an explicit {@code $table = 'parents'}.
 *
 * <p>Unlike teachers and school admins, a parent has <strong>no
 * {@code school_id}</strong>. Their tenant is derived transitively — from the
 * school of their first linked student. That is how {@code AuthService},
 * {@code InjectSchoolData} and {@code CheckSchoolStatus} all resolve it:
 * {@code $user->parent?->students?->first()?->school_id}. A parent with children
 * at two schools therefore resolves to whichever student sorts first, which is
 * a latent ambiguity in the source (preserved here).
 */
@Entity
@Table(name = "parents")
@SQLDelete(sql = "UPDATE parents SET deleted_at = CURRENT_TIMESTAMP WHERE id = ?")
@SQLRestriction("deleted_at IS NULL")
public class ParentProfile extends SoftDeletableEntity {

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "phone", nullable = false)
    private String phone;

    @Column(name = "alternate_phone")
    private String alternatePhone;

    @Convert(converter = EnumConverters.GenderConverter.class)
    @Column(name = "gender", nullable = false)
    private Gender gender;

    @Column(name = "occupation")
    private String occupation;

    @Column(name = "profile_photo")
    private String profilePhoto;

    @Column(name = "address", nullable = false, columnDefinition = "text")
    private String address;

    /** Default relationship label; the per-child label lives on {@link ParentStudent}. */
    @Column(name = "relationship", nullable = false)
    private String relationship;

    /**
     * Links to children. Mapped through the {@link ParentStudent} entity rather
     * than {@code @ManyToMany}, because {@code parent_student} carries its own
     * columns ({@code relationship}, {@code is_primary}, timestamps) — Eloquent
     * exposes these as pivot attributes.
     */
    @OneToMany(mappedBy = "parent", fetch = FetchType.LAZY)
    private List<ParentStudent> studentLinks = new ArrayList<>();

    /** Public: parent profiles are created by the bulk importer, outside this package. */
    public ParentProfile() {
        // JPA
    }

    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }

    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }

    public String getAlternatePhone() { return alternatePhone; }
    public void setAlternatePhone(String alternatePhone) { this.alternatePhone = alternatePhone; }

    public Gender getGender() { return gender; }
    public void setGender(Gender gender) { this.gender = gender; }

    public String getOccupation() { return occupation; }
    public void setOccupation(String occupation) { this.occupation = occupation; }

    public String getProfilePhoto() { return profilePhoto; }
    public void setProfilePhoto(String profilePhoto) { this.profilePhoto = profilePhoto; }

    public String getAddress() { return address; }
    public void setAddress(String address) { this.address = address; }

    public String getRelationship() { return relationship; }
    public void setRelationship(String relationship) { this.relationship = relationship; }

    public List<ParentStudent> getStudentLinks() { return studentLinks; }
}
