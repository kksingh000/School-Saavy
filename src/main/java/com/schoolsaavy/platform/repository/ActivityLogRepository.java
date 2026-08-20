package com.schoolsaavy.platform.repository;

import com.schoolsaavy.platform.domain.ActivityLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

/**
 * {@code activity_logs}.
 *
 * <p>Extends {@link JpaSpecificationExecutor} because
 * {@code ActivityLogController::index} composes an arbitrary subset of filters
 * (user, action, module, severity, date range, subject) — expressing that as
 * derived query methods would need one per combination.
 */
public interface ActivityLogRepository
        extends JpaRepository<ActivityLog, Long>, JpaSpecificationExecutor<ActivityLog> {

    Page<ActivityLog> findBySchoolIdOrderByCreatedAtDesc(Long schoolId, Pageable pageable);

    Page<ActivityLog> findByUserIdOrderByCreatedAtDesc(Long userId, Pageable pageable);

    List<ActivityLog> findBySubjectTypeAndSubjectIdOrderByCreatedAtDesc(
            String subjectType, Long subjectId);

    /** Backs the statistics endpoint: entry counts grouped by action. */
    @Query("""
           select l.action as action, count(l) as total
           from ActivityLog l
           where l.schoolId = :schoolId and l.createdAt >= :since
           group by l.action
           order by count(l) desc
           """)
    List<ActionCount> countByActionSince(@Param("schoolId") Long schoolId,
                                         @Param("since") Instant since);

    /** Projection for {@link #countByActionSince}. */
    interface ActionCount {
        String getAction();

        long getTotal();
    }
}
