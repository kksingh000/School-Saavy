package com.schoolsaavy.communication.repository;

import com.schoolsaavy.communication.domain.Event;
import com.schoolsaavy.communication.domain.EventPriority;
import com.schoolsaavy.communication.domain.EventType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/**
 * {@code events}.
 *
 * <p>Every read here filters {@code is_published = true} and excludes soft-deleted
 * rows, matching the source's {@code published()} scope — which every event query
 * in {@code EventService} applies. An unpublished event is a draft and is visible
 * only through {@link #findByIdAndSchoolId}, which the admin detail view uses.
 */
public interface EventRepository extends JpaRepository<Event, Long> {

    /** Includes unpublished events — the admin's own view of a draft. */
    @EntityGraph(attributePaths = {"createdBy"})
    @Query("""
           select e from Event e
           where e.id = :id and e.school.id = :schoolId and e.deletedAt is null
           """)
    Optional<Event> findByIdAndSchoolId(@Param("id") Long id, @Param("schoolId") Long schoolId);

    /**
     * The admin list, with every filter optional.
     *
     * <p>{@code audience} matches against the {@code target_audience} JSON array
     * with a {@code LIKE}, which is what the source's {@code forAudience} scope
     * does. It is a substring match on serialised JSON, so an audience tag that is
     * a prefix of another would over-match — preserved, since the tags in use
     * ({@code parents}, {@code teachers}, {@code students}) do not collide.
     */
    @EntityGraph(attributePaths = {"createdBy"})
    @Query("""
           select e from Event e
           where e.school.id = :schoolId
             and e.deletedAt is null
             and (:includeUnpublished = true or e.published = true)
             and (:type is null or e.type = :type)
             and (:priority is null or e.priority = :priority)
             and (:from is null or e.eventDate >= :from)
             and (:to is null or e.eventDate <= :to)
             and (:audience is null or lower(cast(e.targetAudience as string)) like :audience)
           order by e.eventDate desc, e.startTime asc, e.id desc
           """)
    Page<Event> search(@Param("schoolId") Long schoolId,
                       @Param("type") EventType type,
                       @Param("priority") EventPriority priority,
                       @Param("from") LocalDate from,
                       @Param("to") LocalDate to,
                       @Param("audience") String audience,
                       @Param("includeUnpublished") boolean includeUnpublished,
                       Pageable pageable);

    /** Published events on a given date, earliest start time first. */
    @EntityGraph(attributePaths = {"createdBy"})
    @Query("""
           select e from Event e
           where e.school.id = :schoolId
             and e.deletedAt is null
             and e.published = true
             and e.eventDate = :date
           order by e.startTime asc, e.id asc
           """)
    List<Event> findOnDate(@Param("schoolId") Long schoolId, @Param("date") LocalDate date);

    /**
     * Published events from a date onwards.
     *
     * <p>{@code upcoming()} in the source is {@code event_date >= today}, so an
     * event happening later <em>today</em> is upcoming — and also appears in
     * today's events. Both lists are meant to overlap.
     */
    @EntityGraph(attributePaths = {"createdBy"})
    @Query("""
           select e from Event e
           where e.school.id = :schoolId
             and e.deletedAt is null
             and e.published = true
             and e.eventDate >= :from
             and (:type is null or e.type = :type)
             and (:priority is null or e.priority = :priority)
           order by e.eventDate asc, e.startTime asc, e.id asc
           """)
    List<Event> findUpcoming(@Param("schoolId") Long schoolId,
                             @Param("from") LocalDate from,
                             @Param("type") EventType type,
                             @Param("priority") EventPriority priority);

    /** Published events within a date range — the calendar view. */
    @EntityGraph(attributePaths = {"createdBy"})
    @Query("""
           select e from Event e
           where e.school.id = :schoolId
             and e.deletedAt is null
             and e.published = true
             and e.eventDate between :from and :to
           order by e.eventDate asc, e.startTime asc, e.id asc
           """)
    List<Event> findBetween(@Param("schoolId") Long schoolId,
                            @Param("from") LocalDate from,
                            @Param("to") LocalDate to);

    /**
     * Published events requiring acknowledgment that a given user has not
     * acknowledged.
     *
     * <p>The {@code whereDoesntHave} in the source, expressed as {@code not exists}.
     */
    @EntityGraph(attributePaths = {"createdBy"})
    @Query("""
           select e from Event e
           where e.school.id = :schoolId
             and e.deletedAt is null
             and e.published = true
             and e.requiresAcknowledgment = true
             and not exists (
               select 1 from EventAcknowledgment a
               where a.event.id = e.id and a.user.id = :userId)
           order by e.eventDate asc, e.id asc
           """)
    List<Event> findUnacknowledgedBy(@Param("schoolId") Long schoolId,
                                     @Param("userId") Long userId);

    @Query("""
           select count(e) from Event e
           where e.school.id = :schoolId and e.deletedAt is null and e.published = true
             and (:from is null or e.eventDate >= :from)
             and (:to is null or e.eventDate <= :to)
           """)
    long countPublished(@Param("schoolId") Long schoolId,
                        @Param("from") LocalDate from,
                        @Param("to") LocalDate to);

    @Query("""
           select e.type as key, count(e) as total from Event e
           where e.school.id = :schoolId and e.deletedAt is null and e.published = true
           group by e.type
           """)
    List<TypeCount> countByType(@Param("schoolId") Long schoolId);

    @Query("""
           select e.priority as key, count(e) as total from Event e
           where e.school.id = :schoolId and e.deletedAt is null and e.published = true
           group by e.priority
           """)
    List<PriorityCount> countByPriority(@Param("schoolId") Long schoolId);

    @Query("""
           select count(e) from Event e
           where e.school.id = :schoolId
             and e.deletedAt is null
             and e.published = true
             and e.requiresAcknowledgment = true
             and not exists (
               select 1 from EventAcknowledgment a
               where a.event.id = e.id and a.user.id = :userId)
           """)
    long countUnacknowledgedBy(@Param("schoolId") Long schoolId, @Param("userId") Long userId);

    interface TypeCount {
        EventType getKey();

        Long getTotal();
    }

    interface PriorityCount {
        EventPriority getKey();

        Long getTotal();
    }
}
