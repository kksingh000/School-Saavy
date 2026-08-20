package com.schoolsaavy.communication.service;

import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.communication.domain.Notification;
import com.schoolsaavy.communication.domain.NotificationPriority;
import com.schoolsaavy.communication.domain.NotificationTarget;
import com.schoolsaavy.communication.domain.NotificationType;
import com.schoolsaavy.communication.repository.NotificationRepository;
import com.schoolsaavy.identity.repository.ParentStudentRepository;
import com.schoolsaavy.identity.repository.SchoolRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds and sends a notification addressed to a student's parents.
 *
 * <p>The source spreads this over <b>17 queued jobs</b> in
 * {@code app/Jobs/Notifications}, each of which repeats the same four steps: look
 * up the student, find their parents, assemble a payload, hand it to
 * {@code NotificationService}. The only thing that varies between them is the
 * title, body, type, priority and data block — so that is what this takes as
 * arguments, and the four steps are written once.
 *
 * <p>Listeners call {@link #notifyParentsOf}; the composing lives here rather than
 * in each listener so a change to how parents are resolved is made in one place.
 */
@Service
public class NotificationComposer {

    private static final Logger log = LoggerFactory.getLogger(NotificationComposer.class);

    private final NotificationRepository notifications;
    private final NotificationSender sender;
    private final ParentStudentRepository guardians;
    private final SchoolRepository schools;

    public NotificationComposer(NotificationRepository notifications,
                                NotificationSender sender,
                                ParentStudentRepository guardians,
                                SchoolRepository schools) {
        this.notifications = notifications;
        this.sender = sender;
        this.guardians = guardians;
        this.schools = schools;
    }

    /**
     * What varies between the source's 17 jobs.
     *
     * @param actionUrl deep link the mobile client opens on tap; may be null
     */
    public record Message(
            NotificationType type,
            NotificationPriority priority,
            String title,
            String body,
            String actionUrl,
            Map<String, Object> data
    ) {}

    /**
     * Sends a message to every parent of a student.
     *
     * <p>Addressed with {@code target_type = 'parent'} and the parents' user ids,
     * which is exactly what the source's jobs write — see {@link NotificationTarget}
     * on why that value exists despite not being in the published list.
     *
     * <p>Returns quietly when the student has no parent with an account. That is a
     * normal state, not an error: a school may have imported students before their
     * guardians.
     */
    @Transactional
    public void notifyParentsOf(Long schoolId, Long studentId, Message message) {
        List<Long> parentUserIds = guardians.findParentUserIdsForStudent(studentId);

        if (parentUserIds.isEmpty()) {
            log.debug("Student {} has no parent accounts; skipping {} notification",
                    studentId, message.type().getValue());
            return;
        }

        // The listener runs after commit, off the request thread, so nothing has
        // bound a tenant. The send path needs one for its audience queries.
        TenantContext.Scope previous = TenantContext.isBound() ? TenantContext.current() : null;
        try {
            TenantContext.set(new TenantContext.Scope(schoolId, null, null, null));
            send(schoolId, studentId, parentUserIds, message);

        } finally {
            if (previous == null) {
                TenantContext.clear();
            } else {
                TenantContext.set(previous);
            }
        }
    }

    private void send(Long schoolId, Long studentId, List<Long> parentUserIds, Message message) {
        var school = schools.findById(schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("School not found"));

        Map<String, Object> data = new LinkedHashMap<>();
        if (message.data() != null) {
            data.putAll(message.data());
        }
        data.put("student_id", studentId);

        Notification notification = new Notification();
        notification.setSchool(school);
        notification.setType(message.type());
        notification.setPriority(message.priority());
        notification.setTitle(message.title());
        notification.setMessage(message.body());
        notification.setTargetType(NotificationTarget.PARENT);
        notification.setTargetIds(parentUserIds);
        notification.setActionUrl(message.actionUrl());
        notification.setData(data);
        // is_urgent is set independently of priority in the source and the two can
        // disagree; derived here so an urgent notification actually reads as one.
        notification.setUrgent(message.priority() == NotificationPriority.URGENT);

        Notification saved = notifications.save(notification);

        log.info("Composed {} notification {} for student {} -> {} parent(s)",
                message.type().getValue(), saved.getId(), studentId, parentUserIds.size());

        sender.send(saved);
    }
}
