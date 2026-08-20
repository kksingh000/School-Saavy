package com.schoolsaavy.communication.repository;

import com.schoolsaavy.communication.domain.Notification;
import com.schoolsaavy.communication.domain.NotificationStatus;
import com.schoolsaavy.communication.domain.NotificationType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/** {@code notifications}. */
public interface NotificationRepository extends JpaRepository<Notification, Long> {

    @EntityGraph(attributePaths = {"sender"})
    Optional<Notification> findByIdAndSchoolId(Long id, Long schoolId);

    /**
     * The admin list, with every filter optional.
     *
     * <p>Written as one statement with {@code :param is null} guards rather than
     * assembled dynamically, so the database sees a single cacheable prepared
     * statement instead of a different one per filter combination.
     */
    @EntityGraph(attributePaths = {"sender"})
    @Query("""
           select n from Notification n
           where n.school.id = :schoolId
             and (:type is null or n.type = :type)
             and (:status is null or n.status = :status)
             and (:from is null or n.createdAt >= :from)
             and (:to is null or n.createdAt <= :to)
           order by n.createdAt desc, n.id desc
           """)
    Page<Notification> search(@Param("schoolId") Long schoolId,
                              @Param("type") NotificationType type,
                              @Param("status") NotificationStatus status,
                              @Param("from") java.time.Instant from,
                              @Param("to") java.time.Instant to,
                              Pageable pageable);

    /**
     * Scheduled notifications whose time has come.
     *
     * <p>Drives the dispatch sweep. Ordered oldest-first so a backlog drains in
     * the order it was scheduled rather than newest-first.
     */
    @Query("""
           select n from Notification n
           where n.status in (com.schoolsaavy.communication.domain.NotificationStatus.SCHEDULED,
                              com.schoolsaavy.communication.domain.NotificationStatus.PENDING)
             and n.scheduledAt is not null
             and n.scheduledAt <= :now
           order by n.scheduledAt asc, n.id asc
           """)
    List<Notification> findDueForDispatch(@Param("now") LocalDateTime now);

    /** Counts by status for the stats endpoint, in one pass over the table. */
    @Query("""
           select n.status as status, count(n) as total
           from Notification n
           where n.school.id = :schoolId
             and (:from is null or n.createdAt >= :from)
             and (:to is null or n.createdAt <= :to)
           group by n.status
           """)
    List<StatusCount> countByStatus(@Param("schoolId") Long schoolId,
                                    @Param("from") java.time.Instant from,
                                    @Param("to") java.time.Instant to);

    /** Delivery totals for the stats endpoint. */
    @Query("""
           select coalesce(sum(n.totalRecipients), 0) as recipients,
                  coalesce(sum(n.successfulSends), 0) as successful,
                  coalesce(sum(n.failedSends), 0) as failed
           from Notification n
           where n.school.id = :schoolId
             and (:from is null or n.createdAt >= :from)
             and (:to is null or n.createdAt <= :to)
           """)
    DeliveryTotals deliveryTotals(@Param("schoolId") Long schoolId,
                                  @Param("from") java.time.Instant from,
                                  @Param("to") java.time.Instant to);

    interface StatusCount {
        NotificationStatus getStatus();

        Long getTotal();
    }

    interface DeliveryTotals {
        Long getRecipients();

        Long getSuccessful();

        Long getFailed();
    }
}
