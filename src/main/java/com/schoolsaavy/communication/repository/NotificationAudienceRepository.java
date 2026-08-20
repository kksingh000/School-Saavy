package com.schoolsaavy.communication.repository;

import com.schoolsaavy.identity.domain.User;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;

/**
 * Resolves a notification's audience to actual {@link User} rows.
 *
 * <p>The counterpart of {@code NotificationService}'s four private
 * {@code getAllParents} / {@code getAllTeachers} / {@code getClassParents} /
 * {@code getClassTeachers} methods.
 *
 * <p>It extends {@code JpaRepository<User, Long>} purely to give Spring Data a
 * managed type to attach these queries to; it is an audience-resolution port, not
 * a general user repository — identity owns that.
 *
 * <h2>A32 — the class queries were not school-scoped</h2>
 * {@code getClassParents($schoolId, $classIds)} accepts a school id and
 * <b>never uses it</b>, filtering on class ids alone. Class ids are globally
 * unique so it happens to return the right people, but a caller passing a class id
 * from another tenant would address that tenant's parents. Every query here is
 * scoped by {@code school_id} as well.
 *
 * <p>All four filter on {@code users.is_active}, matching the source: a
 * deactivated account is not notified.
 */
public interface NotificationAudienceRepository extends JpaRepository<User, Long> {

    /**
     * Every active parent with at least one student in the school.
     *
     * <p>{@code parents} carries no {@code school_id} of its own — a parent
     * belongs to a school only through their children — so the tenant filter lands
     * on the student.
     *
     * <p>{@code distinct} because a parent with several children in the school
     * would otherwise appear once per child.
     */
    @Query("""
           select distinct u from User u
           where u.userType = com.schoolsaavy.identity.domain.UserType.PARENT
             and u.active = true
             and exists (
               select 1 from ParentStudent ps
               join ps.parent p
               where p.user.id = u.id
                 and ps.student.school.id = :schoolId
                 and ps.student.deletedAt is null)
           order by u.id asc
           """)
    List<User> findActiveParentsForSchool(@Param("schoolId") Long schoolId);

    /** Every active teacher employed by the school. */
    @Query("""
           select distinct u from User u
           where u.userType = com.schoolsaavy.identity.domain.UserType.TEACHER
             and u.active = true
             and exists (
               select 1 from Teacher t
               where t.user.id = u.id and t.school.id = :schoolId)
           order by u.id asc
           """)
    List<User> findActiveTeachersForSchool(@Param("schoolId") Long schoolId);

    /**
     * Parents of students currently enrolled in any of the given classes.
     *
     * <p>Scoped by school as well as class — the A32 fix. Restricted to
     * <em>active</em> enrolments, so a parent whose child left the class last term
     * is not notified about it.
     */
    @Query("""
           select distinct u from User u
           where u.userType = com.schoolsaavy.identity.domain.UserType.PARENT
             and u.active = true
             and exists (
               select 1 from ParentStudent ps
               join ps.parent p
               join ClassStudent cs on cs.student.id = ps.student.id
               where p.user.id = u.id
                 and ps.student.school.id = :schoolId
                 and ps.student.deletedAt is null
                 and cs.classRoom.id in :classIds
                 and cs.active = true)
           order by u.id asc
           """)
    List<User> findActiveParentsForClasses(@Param("schoolId") Long schoolId,
                                           @Param("classIds") Collection<Long> classIds);

    /**
     * Teachers assigned to any of the given classes.
     *
     * <p>"Assigned" means {@code classes.class_teacher_id} — the homeroom teacher.
     * A subject teacher who takes the class for one period is <b>not</b> included,
     * because {@code Teacher::classes()} is a {@code hasMany} on that column alone.
     * Preserved as-is: widening it would notify staff the source never notifies.
     */
    @Query("""
           select distinct u from User u
           where u.userType = com.schoolsaavy.identity.domain.UserType.TEACHER
             and u.active = true
             and exists (
               select 1 from ClassRoom c
               join c.classTeacher t
               where t.user.id = u.id
                 and c.school.id = :schoolId
                 and c.id in :classIds)
           order by u.id asc
           """)
    List<User> findActiveTeachersForClasses(@Param("schoolId") Long schoolId,
                                            @Param("classIds") Collection<Long> classIds);

    /**
     * Named users, filtered to active accounts in the school.
     *
     * <p>The source's {@code getSpecificUsers($ids)} does neither: it loads the ids
     * verbatim with no school filter and no active check, so a stale id from
     * another tenant would be notified. Scoped here for the same reason as A32.
     */
    @Query("""
           select distinct u from User u
           where u.id in :userIds
             and u.active = true
             and (exists (
                   select 1 from Teacher t
                   where t.user.id = u.id and t.school.id = :schoolId)
                  or exists (
                   select 1 from ParentStudent ps
                   join ps.parent p
                   where p.user.id = u.id
                     and ps.student.school.id = :schoolId
                     and ps.student.deletedAt is null)
                  or exists (
                   select 1 from SchoolAdmin sa
                   where sa.user.id = u.id and sa.school.id = :schoolId))
           order by u.id asc
           """)
    List<User> findActiveUsersInSchool(@Param("schoolId") Long schoolId,
                                       @Param("userIds") Collection<Long> userIds);
}
