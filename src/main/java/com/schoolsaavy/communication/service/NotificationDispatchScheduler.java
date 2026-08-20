package com.schoolsaavy.communication.service;

import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.communication.domain.Notification;
import com.schoolsaavy.communication.repository.NotificationRepository;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Sends notifications whose scheduled time has arrived.
 *
 * <h2>A37 — the machinery exists but nothing triggers it</h2>
 * The source has all the pieces: {@code NotificationService::processScheduledNotifications()},
 * a queued job {@code ProcessScheduledNotifications}, and two artisan commands
 * ({@code notifications:process-scheduled} and {@code ProcessNotifications},
 * which dispatches the job).
 *
 * <p>What it does not have is a trigger. {@code routes/console.php} schedules
 * exactly seven commands — one for assessments, five for fees, one for attendance
 * — and <b>none of them is a notification command</b>. Unless operations invoke
 * {@code notifications:process-scheduled} from an external cron, a notification
 * created with a {@code scheduled_at} is written with {@code status = 'scheduled'}
 * and sits there.
 *
 * <p>This sweep supplies the missing trigger, running the same logic on a cron the
 * application owns.
 *
 * <p><b>Operational note for cutover:</b> if that external cron was never in
 * place, the first run picks up every scheduled notification whose time has
 * passed and sends them all. Check for a backlog and clear or expire it before
 * deploying — called out in the migration matrix's open items.
 */
@Service
public class NotificationDispatchScheduler {

    private static final Logger log = LoggerFactory.getLogger(NotificationDispatchScheduler.class);

    /**
     * How many to send per sweep.
     *
     * <p>Bounded so one run cannot spend an unbounded time on a backlog; the
     * remainder is picked up by the next tick a minute later.
     */
    private static final int BATCH_LIMIT = 50;

    private final NotificationRepository notifications;
    private final NotificationSender sender;

    public NotificationDispatchScheduler(NotificationRepository notifications,
                                         NotificationSender sender) {
        this.notifications = notifications;
        this.sender = sender;
    }

    /**
     * Every minute — the finest granularity a scheduled time is expressed in.
     *
     * <p>{@code lockAtMostFor} exceeds the interval because a large send genuinely
     * takes longer than a minute; overlapping runs would send twice.
     */
    @Scheduled(cron = "0 * * * * *", zone = "${APP_TIMEZONE:UTC}")
    @SchedulerLock(name = "notifications-dispatch", lockAtMostFor = "PT10M", lockAtLeastFor = "PT5S")
    public void sweep() {
        int sent = dispatchDue(LocalDateTime.now());
        if (sent > 0) {
            log.info("Dispatched {} scheduled notification(s)", sent);
        }
    }

    /**
     * Sends every scheduled notification due at {@code now}.
     *
     * <p>Exposed with an explicit time so it can be driven from a test rather than
     * only through the cron trigger.
     */
    public int dispatchDue(LocalDateTime now) {
        List<Notification> due = pickUp(now);
        int sent = 0;

        for (Notification notification : due) {
            // Each notification is sent under its own tenant. The scheduler runs
            // outside any request, so nothing has bound a school — and the send
            // path reads TenantContext indirectly through the audience queries.
            try {
                TenantContext.set(new TenantContext.Scope(
                        notification.getSchool().getId(), null, null, null));
                sender.send(notification);
                sent++;
            } catch (RuntimeException e) {
                // One school's bad notification must not stop the others.
                log.error("Failed to dispatch scheduled notification {}", notification.getId(), e);
            } finally {
                TenantContext.clear();
            }
        }
        return sent;
    }

    /**
     * The due notifications, capped at {@link #BATCH_LIMIT}.
     *
     * <p>No {@code @Transactional} here on purpose: this is called from
     * {@link #dispatchDue} on the same bean, and Spring's transaction proxy does
     * not intercept self-invocation — the annotation would read as a boundary that
     * does not exist. The repository call is transactional in its own right, which
     * is all a single read needs.
     */
    private List<Notification> pickUp(LocalDateTime now) {
        List<Notification> due = notifications.findDueForDispatch(now);
        return due.size() > BATCH_LIMIT ? due.subList(0, BATCH_LIMIT) : due;
    }
}
