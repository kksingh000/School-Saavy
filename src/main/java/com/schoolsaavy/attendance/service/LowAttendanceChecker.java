package com.schoolsaavy.attendance.service;

import com.schoolsaavy.attendance.domain.Attendance;
import com.schoolsaavy.attendance.domain.AttendanceStatus;
import com.schoolsaavy.attendance.event.AttendanceEvents;
import com.schoolsaavy.attendance.repository.AttendanceRepository;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.repository.SchoolRepository;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * The weekly low-attendance sweep — counterpart of the
 * {@code attendance:check-low} artisan command.
 *
 * <p>Source schedule:
 * <pre>{@code
 * Schedule::command('attendance:check-low --threshold=75 --days=30')
 *     ->weeklyOn(1, '08:00')   // Monday 08:00
 *     ->withoutOverlapping();
 * }</pre>
 *
 * <p>{@code withoutOverlapping()} becomes {@code @SchedulerLock}: the application
 * runs multiple instances, so a plain {@code @Scheduled} would fire the sweep once
 * per instance and notify every parent N times.
 *
 * <p>The threshold comparison happens in SQL rather than in Java — see
 * {@link AttendanceRepository#findLowAttendance} — so a school with years of
 * history does not get loaded into memory on a Monday morning.
 */
@Service
public class LowAttendanceChecker {

    private static final Logger log = LoggerFactory.getLogger(LowAttendanceChecker.class);

    /** {@code --threshold=75}. */
    private final double thresholdPercent;

    /** {@code --days=30}. */
    private final int lookbackDays;

    /** Consecutive absences that trigger their own alert. */
    private final int consecutiveAbsenceDays;

    private final AttendanceRepository attendanceRepository;
    private final SchoolRepository schoolRepository;
    private final ApplicationEventPublisher events;

    public LowAttendanceChecker(
            AttendanceRepository attendanceRepository,
            SchoolRepository schoolRepository,
            ApplicationEventPublisher events,
            @Value("${schoolsaavy.attendance.low-threshold-percent:75}") double thresholdPercent,
            @Value("${schoolsaavy.attendance.lookback-days:30}") int lookbackDays,
            @Value("${schoolsaavy.attendance.consecutive-absence-days:3}") int consecutiveAbsenceDays) {
        this.attendanceRepository = attendanceRepository;
        this.schoolRepository = schoolRepository;
        this.events = events;
        this.thresholdPercent = thresholdPercent;
        this.lookbackDays = lookbackDays;
        this.consecutiveAbsenceDays = consecutiveAbsenceDays;
    }

    /**
     * Mondays at 08:00, matching {@code weeklyOn(1, '08:00')}.
     *
     * <p>The lock is held for at most 30 minutes and at least 1, so a crashed run
     * cannot block the next week and a fast run cannot double-fire.
     */
    @Scheduled(cron = "0 0 8 * * MON", zone = "${APP_TIMEZONE:UTC}")
    @SchedulerLock(name = "attendance-check-low", lockAtMostFor = "PT30M", lockAtLeastFor = "PT1M")
    public void weeklySweep() {
        LocalDate to = LocalDate.now();
        LocalDate from = to.minusDays(lookbackDays);

        int schools = 0;
        int alerts = 0;
        for (School school : schoolRepository.findAll()) {
            if (!school.isActive()) {
                continue;   // deactivated schools are not notified
            }
            schools++;
            alerts += checkSchool(school.getId(), from, to);
        }

        log.info("Low-attendance sweep complete: {} schools, {} alerts raised (window {} to {}, threshold {}%)",
                schools, alerts, from, to, thresholdPercent);
    }

    /**
     * Runs the check for one school. Exposed so it can be invoked directly from a
     * test or an admin trigger without waiting for Monday.
     *
     * @return the number of alerts raised
     */
    @Transactional(readOnly = true)
    public int checkSchool(Long schoolId, LocalDate from, LocalDate to) {
        List<AttendanceRepository.LowAttendanceRow> rows =
                attendanceRepository.findLowAttendance(schoolId, from, to, thresholdPercent);

        for (AttendanceRepository.LowAttendanceRow row : rows) {
            BigDecimal percentage = AttendanceService.percentage(row.getPresentDays(), row.getTotalDays());

            events.publishEvent(new AttendanceEvents.LowAttendanceAlert(
                    schoolId,
                    row.getStudentId(),
                    percentage.doubleValue(),
                    thresholdPercent,
                    row.getTotalDays(),
                    row.getPresentDays(),
                    from,
                    to));
        }
        return rows.size();
    }

    /**
     * Raises an alert when a student has been absent for a run of consecutive
     * recorded days.
     *
     * <p><b>"Consecutive" means consecutive <em>recorded</em> days, not calendar
     * days.</b> Weekends and holidays have no attendance rows, so they neither
     * break a run nor count toward it — which is what makes the rule usable at all.
     * A gap of several weeks between two recorded absences still reads as
     * consecutive; that is inherent to the data and is preserved.
     */
    @Transactional(readOnly = true)
    public boolean checkConsecutiveAbsences(Long schoolId, Long studentId, LocalDate asOf) {
        List<Attendance> recent = attendanceRepository.findRecentForStudent(schoolId, studentId, asOf);

        int run = 0;
        LocalDate runStart = null;
        LocalDate runEnd = null;

        for (Attendance record : recent) {
            if (record.getStatus() != AttendanceStatus.ABSENT) {
                break;      // the run is broken by any non-absent day
            }
            if (runEnd == null) {
                runEnd = record.getDate();
            }
            runStart = record.getDate();
            run++;

            if (run >= consecutiveAbsenceDays) {
                break;      // no need to walk further back
            }
        }

        if (run >= consecutiveAbsenceDays) {
            events.publishEvent(new AttendanceEvents.ConsecutiveAbsencesAlert(
                    schoolId, studentId, run, runStart, runEnd));
            return true;
        }
        return false;
    }
}
