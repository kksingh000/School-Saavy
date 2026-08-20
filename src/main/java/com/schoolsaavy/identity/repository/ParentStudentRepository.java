package com.schoolsaavy.identity.repository;

import com.schoolsaavy.identity.domain.ParentStudent;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/** {@code parent_student} — the guardian link. */
public interface ParentStudentRepository extends JpaRepository<ParentStudent, Long> {

    @EntityGraph(attributePaths = {"student", "student.school"})
    List<ParentStudent> findByParentIdOrderByIdAsc(Long parentId);

    List<ParentStudent> findByStudentId(Long studentId);

    /**
     * The ids of a parent user's children at a school.
     *
     * <p>Keyed on the parent's {@code users} row rather than their {@code parents}
     * profile, because callers hold a security principal, not a profile.
     *
     * <p>Soft-deleted students are excluded: a withdrawn child should not keep
     * conferring access on their parent.
     */
    @Query("""
           select ps.student.id from ParentStudent ps
           where ps.parent.user.id = :parentUserId
             and ps.student.school.id = :schoolId
             and ps.student.deletedAt is null
           order by ps.id asc
           """)
    List<Long> findStudentIdsForParentUser(@Param("parentUserId") Long parentUserId,
                                           @Param("schoolId") Long schoolId);

    /**
     * One student id, but only if that student really is this parent's child.
     *
     * <p>Returns empty otherwise, which is what stops a parent naming an arbitrary
     * student id to inherit that child's camera or gallery access. Returns a list
     * rather than an {@code Optional} so callers can treat both lookups uniformly.
     */
    @Query("""
           select ps.student.id from ParentStudent ps
           where ps.parent.user.id = :parentUserId
             and ps.student.id = :studentId
             and ps.student.school.id = :schoolId
             and ps.student.deletedAt is null
           """)
    List<Long> findOwnedStudentId(@Param("parentUserId") Long parentUserId,
                                  @Param("studentId") Long studentId,
                                  @Param("schoolId") Long schoolId);

    /**
     * Resolves a parent's tenant.
     *
     * <p>Parents carry no {@code school_id} of their own; the PHP code derives it
     * as {@code $user->parent?->students?->first()?->school_id} — used identically
     * by {@code AuthService}, {@code InjectSchoolData} and {@code CheckSchoolStatus}.
     * Eloquent's {@code first()} on an unordered {@code belongsToMany} takes
     * whatever the database returns first, which in practice is pivot insertion
     * order, so ordering by {@code parent_student.id} reproduces it.
     *
     * <p>A parent with children at two schools resolves to one of them
     * arbitrarily. That ambiguity is in the source and is preserved rather than
     * silently changed.
     */
    @Query("""
           select ps.student.school.id from ParentStudent ps
           where ps.parent.id = :parentId
           order by ps.id asc
           limit 1
           """)
    Optional<Long> findFirstSchoolIdByParentId(@Param("parentId") Long parentId);

    /**
     * The user ids of a student's parents.
     *
     * <p>Only parents who have a user account — a guardian recorded without one
     * cannot be notified, and the source's jobs skip them with
     * {@code if ($parent->user)}.
     *
     * <p>Ordered so the primary guardian comes first, then by link id, which makes
     * the recipient list stable between sends.
     */
    @Query("""
           select ps.parent.user.id from ParentStudent ps
           where ps.student.id = :studentId
             and ps.parent.user is not null
             and ps.parent.user.active = true
           order by ps.primary desc, ps.id asc
           """)
    List<Long> findParentUserIdsForStudent(@Param("studentId") Long studentId);
}
