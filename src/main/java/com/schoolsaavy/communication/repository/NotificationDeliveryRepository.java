package com.schoolsaavy.communication.repository;

import com.schoolsaavy.communication.domain.DeliveryStatus;
import com.schoolsaavy.communication.domain.NotificationDelivery;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

/**
 * {@code notification_deliveries}.
 *
 * <p>The table carries no {@code school_id}; tenancy is reached through the
 * notification, so every school-scoped query here joins explicitly rather than
 * inferring the tenant from the recipient.
 */
public interface NotificationDeliveryRepository extends JpaRepository<NotificationDelivery, Long> {

    @EntityGraph(attributePaths = {"user"})
    List<NotificationDelivery> findByNotificationIdOrderByCreatedAtDesc(Long notificationId);

    List<NotificationDelivery> findByNotificationIdAndStatus(Long notificationId, DeliveryStatus status);

    /**
     * A recipient's own notification feed — what a parent's app lists.
     *
     * <p>Ordered newest-first on the notification's creation, not the delivery's:
     * a retried delivery would otherwise jump to the top of a parent's list.
     */
    @EntityGraph(attributePaths = {"notification"})
    @Query("""
           select d from NotificationDelivery d
           where d.user.id = :userId
             and (:unreadOnly = false or d.readAt is null)
           order by d.notification.createdAt desc, d.id desc
           """)
    Page<NotificationDelivery> findForUser(@Param("userId") Long userId,
                                           @Param("unreadOnly") boolean unreadOnly,
                                           Pageable pageable);

    /** One recipient's delivery of one notification — the read/ack target. */
    @Query("""
           select d from NotificationDelivery d
           where d.notification.id = :notificationId and d.user.id = :userId
           """)
    Optional<NotificationDelivery> findForUserAndNotification(
            @Param("notificationId") Long notificationId, @Param("userId") Long userId);

    long countByUserIdAndReadAtIsNull(Long userId);

    /** Roll-up used to resolve a notification's terminal status. */
    @Query("""
           select
             sum(case when d.status = com.schoolsaavy.communication.domain.DeliveryStatus.FAILED
                      then 1 else 0 end) as failed,
             sum(case when d.status <> com.schoolsaavy.communication.domain.DeliveryStatus.FAILED
                       and d.status <> com.schoolsaavy.communication.domain.DeliveryStatus.PENDING
                      then 1 else 0 end) as succeeded,
             count(d) as total
           from NotificationDelivery d
           where d.notification.id = :notificationId
           """)
    DeliveryCounts countsFor(@Param("notificationId") Long notificationId);

    interface DeliveryCounts {
        Long getFailed();

        Long getSucceeded();

        Long getTotal();
    }
}
