package com.schoolsaavy.assessment.repository;

import com.schoolsaavy.assessment.domain.Assessment;
import com.schoolsaavy.assessment.domain.AssessmentStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** {@code assessments}. */
public interface AssessmentRepository extends JpaRepository<Assessment, Long> {

    @EntityGraph(attributePaths = {"assessmentType", "classRoom", "subject", "teacher"})
    Page<Assessment> findBySchoolId(Long schoolId, Pageable pageable);

    Optional<Assessment> findByIdAndSchoolId(Long id, Long schoolId);

    @EntityGraph(attributePaths = {"assessmentType", "subject", "teacher"})
    Page<Assessment> findBySchoolIdAndClassRoomId(Long schoolId, Long classId, Pageable pageable);

    @EntityGraph(attributePaths = {"assessmentType", "classRoom", "teacher"})
    Page<Assessment> findBySchoolIdAndSubjectId(Long schoolId, Long subjectId, Pageable pageable);

    @EntityGraph(attributePaths = {"classRoom", "subject", "teacher"})
    Page<Assessment> findBySchoolIdAndAssessmentTypeId(Long schoolId, Long typeId, Pageable pageable);

    Page<Assessment> findBySchoolIdAndTeacherId(Long schoolId, Long teacherId, Pageable pageable);

    /** Scheduled work still ahead — the "upcoming" view. */
    @Query("""
           select a from Assessment a
           where a.school.id = :schoolId and a.active = true
             and a.assessmentDate >= :from
             and a.status <> com.schoolsaavy.assessment.domain.AssessmentStatus.CANCELLED
           order by a.assessmentDate asc, a.startTime asc
           """)
    Page<Assessment> findUpcoming(@Param("schoolId") Long schoolId,
                                  @Param("from") LocalDate from,
                                  Pageable pageable);

    /** Assessments that have finished — the "completed" view. */
    @Query("""
           select a from Assessment a
           where a.school.id = :schoolId and a.active = true
             and a.status in (com.schoolsaavy.assessment.domain.AssessmentStatus.COMPLETED,
                              com.schoolsaavy.assessment.domain.AssessmentStatus.RESULTS_PUBLISHED)
           order by a.assessmentDate desc
           """)
    Page<Assessment> findCompleted(@Param("schoolId") Long schoolId, Pageable pageable);

    /**
     * Candidates for the five-minute status sweep: only assessments whose status
     * the clock is allowed to advance.
     */
    @Query("""
           select a from Assessment a
           where a.active = true
             and a.status in (com.schoolsaavy.assessment.domain.AssessmentStatus.SCHEDULED,
                              com.schoolsaavy.assessment.domain.AssessmentStatus.IN_PROGRESS)
             and a.assessmentDate between :from and :to
           """)
    List<Assessment> findAutoAdvanceCandidates(@Param("from") LocalDate from,
                                               @Param("to") LocalDate to);

    @Query("""
           select a.status as status, count(a) as total from Assessment a
           where a.school.id = :schoolId
           group by a.status
           """)
    List<StatusCount> countByStatus(@Param("schoolId") Long schoolId);

    interface StatusCount {
        AssessmentStatus getStatus();

        long getTotal();
    }
}
