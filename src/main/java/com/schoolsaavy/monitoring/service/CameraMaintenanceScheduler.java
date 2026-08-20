package com.schoolsaavy.monitoring.service;

import com.schoolsaavy.monitoring.domain.CameraAccessLog;
import com.schoolsaavy.monitoring.repository.CameraAccessLogRepository;
import com.schoolsaavy.monitoring.repository.CameraPermissionRepository;
import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Housekeeping for camera monitoring: closing abandoned sessions and expiring
 * lapsed permissions.
 *
 * <p>Neither task exists in the source, and both are recorded as defects rather
 * than presented as improvements.
 *
 * <h2>A41 — abandoned viewing sessions are never closed</h2>
 * A session is opened when a parent starts watching and closed by
 * {@code endSession}. A parent who closes the app, loses signal or force-quits
 * never calls it, leaving a row with a null {@code access_end_time} and a null
 * {@code duration_seconds} forever. Every such session counts as zero seconds in
 * any viewing report, so the numbers understate real usage — and an operator
 * cannot tell an abandoned session from one still running.
 *
 * <h2>A42 — {@code request_status = 'expired'} is never written</h2>
 * The value is in the ENUM and no code path sets it. A {@code temporary} grant
 * whose {@code access_end_time} passed keeps {@code request_status = 'approved'}
 * and {@code access_granted = 1} indefinitely, so the admin list shows lapsed
 * grants as live.
 *
 * <p>Note this sweep corrects the <em>stored status</em> rather than closing a
 * hole: {@link com.schoolsaavy.monitoring.domain.CameraPermission#isActiveAt} and
 * {@code hasActiveGrant} both already refuse an out-of-window grant, so an expired
 * permission never actually let anyone watch.
 */
@Service
public class CameraMaintenanceScheduler {

    private static final Logger log = LoggerFactory.getLogger(CameraMaintenanceScheduler.class);

    private final CameraAccessLogRepository accessLogs;
    private final CameraPermissionRepository permissions;
    private final CameraAccessProperties properties;

    public CameraMaintenanceScheduler(CameraAccessLogRepository accessLogs,
                                      CameraPermissionRepository permissions,
                                      CameraAccessProperties properties) {
        this.accessLogs = accessLogs;
        this.permissions = permissions;
        this.properties = properties;
    }

    /**
     * Every fifteen minutes.
     *
     * <p>Frequent enough that an abandoned session is not counted as open for
     * long, infrequent enough to be negligible load.
     */
    @Scheduled(cron = "0 */15 * * * *", zone = "${APP_TIMEZONE:UTC}")
    @SchedulerLock(name = "camera-close-abandoned-sessions",
            lockAtMostFor = "PT10M", lockAtLeastFor = "PT10S")
    public void closeAbandonedSessionsScheduled() {
        closeAbandonedSessions(LocalDateTime.now());
    }

    /**
     * Closes sessions left open longer than the configured timeout.
     *
     * <p>Each is closed at {@code start + timeout} rather than at {@code now},
     * because that is the last moment the session could plausibly have been live.
     * Closing at {@code now} would attribute hours of watching to a parent who
     * shut their phone.
     *
     * @return how many were closed
     */
    @Transactional
    public int closeAbandonedSessions(LocalDateTime now) {
        LocalDateTime cutoff = now.minus(properties.sessionTimeout());
        List<CameraAccessLog> abandoned = accessLogs.findAbandonedBefore(cutoff);

        if (abandoned.isEmpty()) {
            return 0;
        }

        for (CameraAccessLog session : abandoned) {
            session.close(session.getAccessStartTime().plus(properties.sessionTimeout()));
        }
        accessLogs.saveAll(abandoned);

        log.info("Closed {} abandoned camera session(s) older than {}", abandoned.size(), cutoff);
        return abandoned.size();
    }

    /** Daily at 02:00 — nothing depends on the timing, only that it happens. */
    @Scheduled(cron = "0 0 2 * * *", zone = "${APP_TIMEZONE:UTC}")
    @SchedulerLock(name = "camera-expire-permissions",
            lockAtMostFor = "PT20M", lockAtLeastFor = "PT10S")
    public void expirePermissionsScheduled() {
        expirePermissions(LocalDateTime.now());
    }

    @Transactional
    public int expirePermissions(LocalDateTime now) {
        int expired = permissions.markExpired(now);
        if (expired > 0) {
            log.info("Marked {} camera permission(s) expired", expired);
        }
        return expired;
    }
}
