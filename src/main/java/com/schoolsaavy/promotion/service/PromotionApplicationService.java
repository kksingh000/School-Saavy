package com.schoolsaavy.promotion.service;

import com.schoolsaavy.academics.domain.ClassStudent;
import com.schoolsaavy.academics.repository.ClassStudentRepository;
import com.schoolsaavy.academics.service.RollNumberService;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.promotion.domain.StudentPromotion;
import com.schoolsaavy.promotion.repository.StudentPromotionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Enacts recorded promotions: moves students into their new classes.
 *
 * <p>This is the irreversible half of promotion. Evaluating a student writes a
 * row; applying it rewrites their enrolment, and undoing that afterwards means
 * reconstructing roll numbers by hand.
 *
 * <h2>A53 — the source deletes enrolment history</h2>
 * {@code StudentPromotion::processPromotion()} calls
 * {@code $this->student->classes()->detach()} before attaching the new class.
 * {@code detach()} with no arguments <b>deletes every {@code class_student} row for
 * that student</b> — every past class, roll number, enrolment date and note, gone.
 *
 * <p>The table has {@code is_active} and {@code left_date} columns for exactly this
 * purpose. They are what {@code currentClass} filters on, so deactivating gives
 * identical results for every current-class query while keeping the record of where
 * a student has been. This service deactivates.
 *
 * <p><b>Consequence worth stating:</b> the unique key is
 * {@code (class_id, student_id)}, so a student cannot hold two rows for the same
 * class. The source's delete-then-insert sidestepped that; keeping history means a
 * student returning to a class they were previously in must <em>reuse</em> the
 * existing row. {@link #enrolInto} does that rather than inserting a duplicate,
 * which would violate the constraint.
 */
@Service
public class PromotionApplicationService {

    private static final Logger log = LoggerFactory.getLogger(PromotionApplicationService.class);

    private final StudentPromotionRepository promotions;
    private final ClassStudentRepository enrolments;
    private final RollNumberService rollNumbers;

    public PromotionApplicationService(StudentPromotionRepository promotions,
                                       ClassStudentRepository enrolments,
                                       RollNumberService rollNumbers) {
        this.promotions = promotions;
        this.enrolments = enrolments;
        this.rollNumbers = rollNumbers;
    }

    /** What an application run did. */
    public record ApplicationReport(
            int candidates,
            int applied,
            int skipped,
            List<String> failures
    ) {}

    /**
     * Applies every promotion for a year that has somewhere to go.
     *
     * <p>Each student is moved in <b>its own transaction</b>. The source wraps the
     * whole run in one, so a single bad row rolls back every student already moved —
     * and its inner {@code catch} swallows the error and continues, leaving the
     * outer transaction to commit a partially-applied run anyway. Per-student
     * boundaries mean a failure costs one student, and the report says which.
     *
     * @param promotionIds optional narrowing; null or empty applies all eligible
     */
    public ApplicationReport applyAll(Long academicYearId, List<Long> promotionIds,
                                      Long approverUserId) {
        Long schoolId = TenantContext.requireSchoolId();

        List<StudentPromotion> candidates = promotions.findApplicable(schoolId, academicYearId);

        if (promotionIds != null && !promotionIds.isEmpty()) {
            candidates = candidates.stream()
                    .filter(p -> promotionIds.contains(p.getId()))
                    .toList();
        }

        int applied = 0;
        int skipped = 0;
        List<String> failures = new ArrayList<>();

        for (StudentPromotion promotion : candidates) {
            try {
                if (applyOne(promotion.getId(), approverUserId)) {
                    applied++;
                } else {
                    skipped++;
                }
            } catch (RuntimeException e) {
                // One student's failure must not stop the rest, and must be
                // reported rather than only logged.
                log.error("Failed to apply promotion {} for student {}",
                        promotion.getId(), promotion.getStudent().getId(), e);
                failures.add("Promotion " + promotion.getId() + ": " + e.getMessage());
            }
        }

        log.info("Applied {} of {} promotion(s) for year {} ({} skipped, {} failed)",
                applied, candidates.size(), academicYearId, skipped, failures.size());

        return new ApplicationReport(candidates.size(), applied, skipped, List.copyOf(failures));
    }

    /**
     * Moves one student into their new class.
     *
     * <p>{@code REQUIRES_NEW} so each student commits independently — see
     * {@link #applyAll}.
     *
     * @return whether the student was moved; {@code false} when there was nothing
     *         to do
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean applyOne(Long promotionId, Long approverUserId) {
        Long schoolId = TenantContext.requireSchoolId();

        StudentPromotion promotion = promotions.findByIdAndSchoolId(promotionId, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\StudentPromotion", promotionId));

        if (!promotion.movesClass()) {
            log.debug("Promotion {} has no destination or is not promotable; skipping", promotionId);
            return false;
        }

        Long studentId = promotion.getStudent().getId();
        Long targetClassId = promotion.getToClass().getId();

        // Already there — applying twice must not renumber the student or write a
        // second enrolment. The source has no such check and would detach and
        // re-attach, issuing a fresh roll number each time.
        var existing = enrolments.findCurrentEnrollment(studentId);
        if (existing.isPresent() && existing.get().getClassRoom().getId().equals(targetClassId)) {
            log.debug("Student {} is already enrolled in class {}; skipping",
                    studentId, targetClassId);
            return false;
        }

        closeCurrentEnrolments(studentId);
        enrolInto(promotion);

        return true;
    }

    /**
     * Deactivates a student's current enrolments rather than deleting them.
     *
     * <p>{@code left_date} is stamped so the record shows when they left, which is
     * the whole reason the column exists.
     */
    private void closeCurrentEnrolments(Long studentId) {
        List<ClassStudent> current = enrolments.findByStudentIdAndActiveTrueOrderByIdDesc(studentId);

        for (ClassStudent enrolment : current) {
            enrolment.setActive(false);
            if (enrolment.getLeftDate() == null) {
                enrolment.setLeftDate(LocalDate.now());
            }
        }
        enrolments.saveAll(current);
    }

    /**
     * Enrols the student into their new class.
     *
     * <p>Reuses an existing row for that class if one is there — the unique key is
     * {@code (class_id, student_id)}, so a student returning to a class they were
     * previously in cannot get a second row.
     */
    private void enrolInto(StudentPromotion promotion) {
        Long studentId = promotion.getStudent().getId();
        Long targetClassId = promotion.getToClass().getId();

        ClassStudent enrolment = enrolments
                .findByClassRoomIdAndStudentId(targetClassId, studentId)
                .orElseGet(() -> {
                    ClassStudent fresh = new ClassStudent();
                    fresh.setClassRoom(promotion.getToClass());
                    fresh.setStudent(promotion.getStudent());
                    // Only a new row needs a number; a returning student keeps
                    // the one they had, which the unique key reserved anyway.
                    fresh.setRollNumber(rollNumbers.next(targetClassId));
                    return fresh;
                });

        enrolment.setAcademicYear(promotion.getAcademicYear());
        enrolment.setActive(true);
        enrolment.setLeftDate(null);
        enrolment.setEnrolledDate(LocalDate.now());
        enrolment.setEnrollmentType(ClassStudent.EnrollmentType.PROMOTED);
        enrolment.setEnrollmentNotes("Promoted from " + promotion.getFromClass().getName());

        enrolments.save(enrolment);
    }
}
