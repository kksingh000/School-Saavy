package com.schoolsaavy.assessment.repository;

import com.schoolsaavy.assessment.domain.AssessmentResult;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** {@code assessment_results}. */
public interface AssessmentResultRepository extends JpaRepository<AssessmentResult, Long> {

    /** The unique key: one result per student per assessment. */
    Optional<AssessmentResult> findByAssessmentIdAndStudentId(Long assessmentId, Long studentId);

    @EntityGraph(attributePaths = {"student"})
    List<AssessmentResult> findByAssessmentIdOrderByStudentIdAsc(Long assessmentId);

    List<AssessmentResult> findByAssessmentIdAndStudentIdIn(Long assessmentId, List<Long> studentIds);

    /** Published results only — what a parent or student may see. */
    @EntityGraph(attributePaths = {"assessment", "assessment.subject", "assessment.assessmentType"})
    @Query("""
           select r from AssessmentResult r
           where r.student.id = :studentId and r.resultPublishedAt is not null
           order by r.assessment.assessmentDate desc
           """)
    List<AssessmentResult> findPublishedForStudent(@Param("studentId") Long studentId);

    /** Published results for one student in one subject. */
    @Query("""
           select r from AssessmentResult r
           where r.student.id = :studentId
             and r.assessment.subject.id = :subjectId
             and r.resultPublishedAt is not null
           order by r.assessment.assessmentDate desc
           """)
    List<AssessmentResult> findPublishedForStudentAndSubject(@Param("studentId") Long studentId,
                                                             @Param("subjectId") Long subjectId);

    /** Tenant-safe single load. */
    @Query("""
           select r from AssessmentResult r
           join fetch r.assessment a
           where r.id = :id and a.school.id = :schoolId
           """)
    Optional<AssessmentResult> findByIdForSchool(@Param("id") Long id,
                                                 @Param("schoolId") Long schoolId);

    /**
     * Publishes every result for an assessment in one statement.
     *
     * <p>A bulk update rather than a loop: a large class would otherwise be one
     * write per student, and the timestamp should be identical across the batch.
     * Already-published results are left alone so republishing does not rewrite
     * the original publication time.
     */
    @Modifying
    @Query("""
           update AssessmentResult r
           set r.resultPublishedAt = :at, r.publishedBy.id = :userId
           where r.assessment.id = :assessmentId and r.resultPublishedAt is null
           """)
    int publishAllForAssessment(@Param("assessmentId") Long assessmentId,
                                @Param("userId") Long userId,
                                @Param("at") Instant at);

    /**
     * Class statistics for one assessment.
     *
     * <p>Absent and exempted results are excluded from the average — a student who
     * did not sit the paper should not drag the class average down with a zero.
     */
    @Query("""
           select avg(r.marksObtained) as averageMarks,
                  max(r.marksObtained) as highestMarks,
                  min(r.marksObtained) as lowestMarks,
                  count(r)             as totalCounted
           from AssessmentResult r
           where r.assessment.id = :assessmentId
             and r.resultStatus in (com.schoolsaavy.assessment.domain.ResultStatus.PASS,
                                    com.schoolsaavy.assessment.domain.ResultStatus.FAIL)
           """)
    Statistics statisticsFor(@Param("assessmentId") Long assessmentId);

    @Query("""
           select count(r) from AssessmentResult r
           where r.assessment.id = :assessmentId
             and r.resultStatus = com.schoolsaavy.assessment.domain.ResultStatus.PASS
           """)
    long countPassed(@Param("assessmentId") Long assessmentId);

    long countByAssessmentId(Long assessmentId);

    interface Statistics {
        Double getAverageMarks();

        java.math.BigDecimal getHighestMarks();

        java.math.BigDecimal getLowestMarks();

        long getTotalCounted();
    }
}
