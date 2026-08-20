package com.schoolsaavy.assessment.service;

import com.schoolsaavy.assessment.domain.Assessment;
import com.schoolsaavy.assessment.domain.AssessmentStatus;
import com.schoolsaavy.assessment.repository.AssessmentRepository;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Advances assessment statuses on the clock — counterpart of the
 * {@code assessment:update-status} command.
 *
 * <p>Source schedule:
 * <pre>{@code
 * Schedule::command('assessment:update-status')
 *     ->everyFiveMinutes()
 *     ->withoutOverlapping();
 * }</pre>
 *
 * <p>An assessment moves {@code scheduled} → {@code in_progress} once its start
 * time passes, and → {@code completed} once its end time does. Statuses the clock
 * must not touch — {@code cancelled} and {@code results_published} — are excluded
 * at the query level, so a cancelled exam is never resurrected and a published one
 * is never walked back.
 *
 * <p>The sweep is scoped to a narrow date window rather than the whole table:
 * only assessments dated yesterday, today or tomorrow can possibly need
 * advancing, and the widened window absorbs any timezone skew between the
 * scheduler and the stored dates.
 */
@Service
public class AssessmentStatusScheduler {

    private static final Logger log = LoggerFactory.getLogger(AssessmentStatusScheduler.class);

    private final AssessmentRepository assessmentRepository;

    public AssessmentStatusScheduler(AssessmentRepository assessmentRepository) {
        this.assessmentRepository = assessmentRepository;
    }

    /**
     * Every five minutes, matching {@code everyFiveMinutes()}.
     *
     * <p>{@code lockAtMostFor} is deliberately shorter than the interval so a
     * crashed run cannot block the next one for long.
     */
    @Scheduled(cron = "0 */5 * * * *", zone = "${APP_TIMEZONE:UTC}")
    @SchedulerLock(name = "assessment-update-status", lockAtMostFor = "PT4M", lockAtLeastFor = "PT10S")
    public void sweep() {
        int changed = advanceStatuses(LocalDateTime.now());
        if (changed > 0) {
            log.info("Assessment status sweep advanced {} assessment(s)", changed);
        }
    }

    /**
     * Advances every eligible assessment to the status its schedule implies.
     *
     * <p>Exposed so it can be driven directly from a test with a fixed clock,
     * rather than only through the cron trigger.
     *
     * @return how many rows changed
     */
    @Transactional
    public int advanceStatuses(LocalDateTime now) {
        LocalDate today = now.toLocalDate();

        List<Assessment> candidates = assessmentRepository
                .findAutoAdvanceCandidates(today.minusDays(1), today.plusDays(1));

        int changed = 0;
        for (Assessment assessment : candidates) {
            AssessmentStatus target = assessment.statusAt(now);

            if (target != null && target != assessment.getStatus()) {
                assessment.setStatus(target);
                assessmentRepository.save(assessment);
                changed++;
            }
        }
        return changed;
    }
}
