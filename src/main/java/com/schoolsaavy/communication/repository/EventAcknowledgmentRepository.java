package com.schoolsaavy.communication.repository;

import com.schoolsaavy.communication.domain.EventAcknowledgment;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** {@code event_acknowledgments}. */
public interface EventAcknowledgmentRepository extends JpaRepository<EventAcknowledgment, Long> {

    /**
     * The unique key {@code (event_id, user_id)} — acknowledging twice updates the
     * existing row rather than violating the constraint.
     */
    Optional<EventAcknowledgment> findByEventIdAndUserId(Long eventId, Long userId);

    @EntityGraph(attributePaths = {"user"})
    List<EventAcknowledgment> findByEventIdOrderByAcknowledgedAtDesc(Long eventId);

    long countByEventId(Long eventId);
}
