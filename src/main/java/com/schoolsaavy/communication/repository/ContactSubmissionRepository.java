package com.schoolsaavy.communication.repository;

import com.schoolsaavy.communication.domain.ContactStatus;
import com.schoolsaavy.communication.domain.ContactSubmission;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;
import java.util.List;

/**
 * {@code contact_submissions}.
 *
 * <p>No school filter anywhere: this table has no {@code school_id}. Access is
 * restricted at the endpoint instead, which is admin-only.
 */
public interface ContactSubmissionRepository extends JpaRepository<ContactSubmission, Long> {

    /**
     * The admin queue, newest first.
     *
     * <p>{@code search} matches name, email or school name, lower-cased on both
     * sides so the behaviour does not depend on the column collation.
     */
    @Query("""
           select c from ContactSubmission c
           where (:status is null or c.status = :status)
             and (:from is null or c.createdAt >= :from)
             and (:to is null or c.createdAt <= :to)
             and (:search is null
                  or lower(c.fullName) like :search
                  or lower(c.email) like :search
                  or lower(c.schoolName) like :search)
           order by c.createdAt desc, c.id desc
           """)
    Page<ContactSubmission> search(@Param("status") ContactStatus status,
                                   @Param("from") Instant from,
                                   @Param("to") Instant to,
                                   @Param("search") String search,
                                   Pageable pageable);

    @Query("""
           select c.status as status, count(c) as total
           from ContactSubmission c
           group by c.status
           """)
    List<StatusCount> countByStatus();

    interface StatusCount {
        ContactStatus getStatus();

        Long getTotal();
    }
}
