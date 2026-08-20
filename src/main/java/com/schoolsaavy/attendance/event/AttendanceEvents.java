package com.schoolsaavy.attendance.event;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * Domain events raised when attendance is recorded.
 *
 * <p>Counterparts of {@code App\Events\Attendance\*}. Published with
 * {@code ApplicationEventPublisher} and consumed by
 * {@code @TransactionalEventListener(phase = AFTER_COMMIT)} — reproducing the
 * source's deliberate "fire events after {@code DB::commit()}" ordering, so a
 * rolled-back marking never notifies anyone.
 *
 * <p><b>Listeners land in Module 7</b>, which owns the notification and FCM
 * pipeline. Publishing them now means the attendance code is complete and the
 * wiring is a one-file addition later, rather than a change to this service.
 *
 * <p>Events carry ids, not entities: the listener runs after commit and may run on
 * another thread, where a detached entity's lazy associations would fail.
 */
public final class AttendanceEvents {

    private AttendanceEvents() {
    }

    /** A student was marked absent — {@code StudentMarkedAbsent}. */
    public record StudentMarkedAbsent(
            Long schoolId,
            Long studentId,
            Long attendanceId,
            Long classId,
            LocalDate date
    ) {}

    /**
     * A student arrived late — {@code StudentMarkedLate}.
     *
     * @param arrivalTime taken from {@code check_in_time}; null when not recorded,
     *                    which is the common case since the bulk endpoint does not
     *                    collect it
     */
    public record StudentMarkedLate(
            Long schoolId,
            Long studentId,
            Long attendanceId,
            Long classId,
            LocalDate date,
            LocalTime arrivalTime
    ) {}

    /**
     * A student's attendance fell below the configured threshold —
     * {@code LowAttendanceAlert} / {@code StudentLowAttendance}.
     *
     * <p>Raised by the weekly scheduled check, not by marking.
     */
    public record LowAttendanceAlert(
            Long schoolId,
            Long studentId,
            double attendancePercentage,
            double threshold,
            long totalDays,
            long presentDays,
            LocalDate from,
            LocalDate to
    ) {}

    /** A run of consecutive absences — {@code ConsecutiveAbsencesAlert}. */
    public record ConsecutiveAbsencesAlert(
            Long schoolId,
            Long studentId,
            int consecutiveDays,
            LocalDate from,
            LocalDate to
    ) {}
}
