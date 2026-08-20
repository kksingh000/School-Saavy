package com.schoolsaavy.communication.listener;

import com.schoolsaavy.attendance.event.AttendanceEvents;
import com.schoolsaavy.communication.domain.NotificationPriority;
import com.schoolsaavy.communication.domain.NotificationType;
import com.schoolsaavy.communication.service.NotificationComposer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Turns attendance events into parent notifications.
 *
 * <p>Ports the four listeners in {@code app/Listeners/Attendance} and the jobs they
 * dispatch: {@code SendAbsentNotificationJob}, {@code SendLateNotificationJob},
 * {@code SendLowAttendanceNotificationJob}, {@code SendConsecutiveAbsenceJob}.
 *
 * <p><b>A61:</b> the source's late-arrival job writes {@code priority => 'medium'},
 * which is not a value the {@code notifications.priority} ENUM accepts. Mapped to
 * {@code normal} — see {@link NotificationPriority#fromValue}. It is the only one
 * of the four that is not {@code high}, so treating it as normal preserves the
 * evident intent: a late arrival matters less than an absence.
 */
@Component
public class AttendanceNotificationListener {

    private static final Logger log =
            LoggerFactory.getLogger(AttendanceNotificationListener.class);

    private static final DateTimeFormatter DISPLAY_DATE = DateTimeFormatter.ofPattern("dd MMM yyyy");
    private static final DateTimeFormatter ISO_DATE = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final NotificationComposer composer;

    public AttendanceNotificationListener(NotificationComposer composer) {
        this.composer = composer;
    }

    /** {@code SendAbsentNotification} → {@code SendAbsentNotificationJob}. */
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onAbsent(AttendanceEvents.StudentMarkedAbsent event) {
        safely("absence", event.attendanceId(), () -> {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("attendance_id", event.attendanceId());
            data.put("class_id", event.classId());
            data.put("date", event.date().format(ISO_DATE));
            data.put("notification_type", "student_absent");

            composer.notifyParentsOf(event.schoolId(), event.studentId(),
                    new NotificationComposer.Message(
                            NotificationType.ATTENDANCE,
                            NotificationPriority.HIGH,
                            "❌ Student Absent",
                            "Your child was marked absent on "
                                    + event.date().format(DISPLAY_DATE) + ".",
                            "/attendance/" + event.date().format(ISO_DATE),
                            data));
        });
    }

    /**
     * {@code SendLateArrivalNotification} → {@code SendLateNotificationJob}.
     *
     * <p>The arrival time is usually null — the bulk marking endpoint does not
     * collect {@code check_in_time} — so the body adapts rather than printing
     * "arrived late at null".
     */
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onLate(AttendanceEvents.StudentMarkedLate event) {
        safely("late arrival", event.attendanceId(), () -> {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("attendance_id", event.attendanceId());
            data.put("class_id", event.classId());
            data.put("date", event.date().format(ISO_DATE));
            data.put("arrival_time", event.arrivalTime() == null
                    ? null : event.arrivalTime().format(TIME));
            data.put("notification_type", "student_late");

            String body = event.arrivalTime() == null
                    ? "Your child arrived late on " + event.date().format(DISPLAY_DATE) + "."
                    : "Your child arrived at " + event.arrivalTime().format(TIME) + " on "
                            + event.date().format(DISPLAY_DATE) + ".";

            composer.notifyParentsOf(event.schoolId(), event.studentId(),
                    new NotificationComposer.Message(
                            NotificationType.ATTENDANCE,
                            // A61: the source writes 'medium', which the column
                            // does not accept.
                            NotificationPriority.NORMAL,
                            "⏰ Student Arrived Late",
                            body,
                            "/attendance/" + event.date().format(ISO_DATE),
                            data));
        });
    }

    /** {@code SendLowAttendanceNotification} → {@code SendLowAttendanceNotificationJob}. */
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onLowAttendance(AttendanceEvents.LowAttendanceAlert event) {
        safely("low attendance", event.studentId(), () -> {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("attendance_percentage", event.attendancePercentage());
            data.put("threshold", event.threshold());
            data.put("total_days", event.totalDays());
            data.put("present_days", event.presentDays());
            data.put("period_from", event.from().format(ISO_DATE));
            data.put("period_to", event.to().format(ISO_DATE));
            data.put("notification_type", "low_attendance");

            composer.notifyParentsOf(event.schoolId(), event.studentId(),
                    new NotificationComposer.Message(
                            NotificationType.ATTENDANCE,
                            NotificationPriority.HIGH,
                            "⚠️ Low Attendance Alert",
                            String.format("Your child's attendance is %.1f%%, below the "
                                            + "required %.0f%% (%d of %d days present).",
                                    event.attendancePercentage(), event.threshold(),
                                    event.presentDays(), event.totalDays()),
                            "/attendance/summary",
                            data));
        });
    }

    /** {@code SendConsecutiveAbsenceNotification} → {@code SendConsecutiveAbsenceJob}. */
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onConsecutiveAbsences(AttendanceEvents.ConsecutiveAbsencesAlert event) {
        safely("consecutive absence", event.studentId(), () -> {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("consecutive_days", event.consecutiveDays());
            data.put("period_from", event.from().format(ISO_DATE));
            data.put("period_to", event.to().format(ISO_DATE));
            data.put("notification_type", "consecutive_absence");

            composer.notifyParentsOf(event.schoolId(), event.studentId(),
                    new NotificationComposer.Message(
                            NotificationType.ATTENDANCE,
                            NotificationPriority.HIGH,
                            "🚨 Consecutive Absences Alert",
                            "Your child has been absent for " + event.consecutiveDays()
                                    + " consecutive days. Please contact the school.",
                            "/attendance/summary",
                            data));
        });
    }

    private void safely(String what, Long id, Runnable action) {
        try {
            action.run();
        } catch (RuntimeException e) {
            log.error("Failed to send {} notification for {}", what, id, e);
        }
    }
}
