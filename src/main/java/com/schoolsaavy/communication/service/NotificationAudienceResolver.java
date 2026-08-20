package com.schoolsaavy.communication.service;

import com.schoolsaavy.communication.domain.Notification;
import com.schoolsaavy.communication.domain.NotificationTarget;
import com.schoolsaavy.communication.repository.NotificationAudienceRepository;
import com.schoolsaavy.identity.domain.User;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Works out who a notification goes to — the port of
 * {@code NotificationService::getRecipients()}.
 *
 * <p>Separated from sending so the audience rules can be reasoned about (and
 * tested) on their own. Getting this wrong either misses people or notifies the
 * wrong school's parents, so it is worth its own seam.
 *
 * <p>Recipients are returned <b>de-duplicated</b> and in a stable order. The
 * source's {@code array_merge} for {@code all_school_users} does neither: a user
 * who is both a parent and a teacher at the school appears twice and receives the
 * notification twice. Recorded as A34 and fixed here — a duplicate delivery row
 * would also double-count the success/failure totals.
 */
@Service
public class NotificationAudienceResolver {

    private static final Logger log = LoggerFactory.getLogger(NotificationAudienceResolver.class);

    private final NotificationAudienceRepository audience;

    public NotificationAudienceResolver(NotificationAudienceRepository audience) {
        this.audience = audience;
    }

    /**
     * Resolves the audience for a notification.
     *
     * <p>Returns empty rather than throwing when a target needs ids it was not
     * given — the source passes a null {@code target_classes} straight into a
     * method typed {@code array $classIds}, which is a PHP {@code TypeError} and a
     * 500. An empty audience is the honest outcome: nobody was addressed.
     */
    @Transactional(readOnly = true)
    public List<User> resolve(Notification notification) {
        Long schoolId = notification.getSchool().getId();
        NotificationTarget target = notification.getTargetType();

        if (target == null) {
            log.warn("Notification {} has no target type; nobody will be notified",
                    notification.getId());
            return List.of();
        }

        List<Long> userIds = notification.getTargetIds();
        List<Long> classIds = notification.getTargetClasses();

        if (target.requiresUserIds() && isEmpty(userIds)) {
            log.warn("Notification {} targets {} but carries no target_ids",
                    notification.getId(), target.getValue());
            return List.of();
        }
        if (target.requiresClassIds() && isEmpty(classIds)) {
            // The source would have thrown a TypeError here.
            log.warn("Notification {} targets {} but carries no target_classes",
                    notification.getId(), target.getValue());
            return List.of();
        }

        List<User> recipients = new ArrayList<>();

        if (target.requiresUserIds()) {
            recipients.addAll(audience.findActiveUsersInSchool(schoolId, userIds));
        } else {
            if (target.includesParents()) {
                recipients.addAll(target.requiresClassIds()
                        ? audience.findActiveParentsForClasses(schoolId, classIds)
                        : audience.findActiveParentsForSchool(schoolId));
            }
            if (target.includesTeachers()) {
                recipients.addAll(target.requiresClassIds()
                        ? audience.findActiveTeachersForClasses(schoolId, classIds)
                        : audience.findActiveTeachersForSchool(schoolId));
            }
        }

        return deduplicate(recipients);
    }

    /**
     * Removes repeats while preserving first-seen order.
     *
     * <p>Matters for {@code all_school_users} and {@code class_all_users}, which
     * union two queries that can overlap — someone who teaches at the school and
     * also has a child there is in both.
     */
    private static List<User> deduplicate(List<User> users) {
        Map<Long, User> byId = new LinkedHashMap<>();
        for (User user : users) {
            byId.putIfAbsent(user.getId(), user);
        }
        return List.copyOf(byId.values());
    }

    private static boolean isEmpty(List<Long> ids) {
        return ids == null || ids.isEmpty();
    }
}
