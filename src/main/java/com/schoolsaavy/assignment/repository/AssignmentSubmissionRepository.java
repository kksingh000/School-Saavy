package com.schoolsaavy.assignment.repository;

import com.schoolsaavy.assignment.domain.AssignmentSubmission;
import com.schoolsaavy.assignment.domain.SubmissionStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/** {@code assignment_submissions}. */
public interface AssignmentSubmissionRepository extends JpaRepository<AssignmentSubmission, Long> {

    /** The unique key: one submission per student per assignment. */
    Optional<AssignmentSubmission> findByAssignmentIdAndStudentId(Long assignmentId, Long studentId);

    @EntityGraph(attributePaths = {"student"})
    List<AssignmentSubmission> findByAssignmentIdOrderByStudentIdAsc(Long assignmentId);

    @EntityGraph(attributePaths = {"assignment", "assignment.subject"})
    List<AssignmentSubmission> findByStudentIdOrderByIdDesc(Long studentId);

    /**
     * Loads a submission with the tenant boundary enforced in the query, so a
     * submission id from another school cannot be graded.
     */
    @Query("""
           select s from AssignmentSubmission s
           join fetch s.assignment a
           where s.id = :id and a.school.id = :schoolId
           """)
    Optional<AssignmentSubmission> findByIdForSchool(@Param("id") Long id,
                                                     @Param("schoolId") Long schoolId);

    /** Status tallies for one assignment — backs the submission overview. */
    @Query("""
           select s.status as status, count(s) as total from AssignmentSubmission s
           where s.assignment.id = :assignmentId
           group by s.status
           """)
    List<StatusCount> countByStatusForAssignment(@Param("assignmentId") Long assignmentId);

    long countByAssignmentIdAndStatus(Long assignmentId, SubmissionStatus status);

    /**
     * Average mark across graded submissions for an assignment.
     *
     * <p>Returns null when nothing is graded, or when every graded submission was
     * feedback-only — {@code marks_obtained} is nullable and {@code avg} skips
     * nulls rather than treating them as zero.
     */
    @Query("""
           select avg(s.marksObtained) from AssignmentSubmission s
           where s.assignment.id = :assignmentId
             and s.status = com.schoolsaavy.assignment.domain.SubmissionStatus.GRADED
           """)
    Double averageMarks(@Param("assignmentId") Long assignmentId);

    interface StatusCount {
        SubmissionStatus getStatus();

        long getTotal();
    }
}
