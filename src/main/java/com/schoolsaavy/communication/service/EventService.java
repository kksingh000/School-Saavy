package com.schoolsaavy.communication.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.communication.domain.Event;
import com.schoolsaavy.communication.domain.EventAcknowledgment;
import com.schoolsaavy.communication.domain.EventPriority;
import com.schoolsaavy.communication.domain.EventType;
import com.schoolsaavy.communication.domain.RecurrenceType;
import com.schoolsaavy.communication.repository.EventAcknowledgmentRepository;
import com.schoolsaavy.communication.repository.EventRepository;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.domain.User;
import com.schoolsaavy.identity.repository.SchoolRepository;
import com.schoolsaavy.identity.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * School calendar events — the port of {@code App\Services\EventService}.
 *
 * <h2>A30 — recurrence expansion is now bounded</h2>
 * The source expands a recurring event into one real row per occurrence at
 * creation time, with no cap. {@code recurrence_end_date} is validated only as
 * {@code after:event_date}, so a daily event ending ten years out inserts about
 * 3,650 rows inside a single web request.
 *
 * <p>{@link #MAX_OCCURRENCES} caps that at a year of daily occurrences. A request
 * that would exceed it is <b>rejected with a clear message</b> rather than
 * silently truncated — quietly creating 366 of the 3,650 events an admin asked for
 * would be worse than telling them no.
 */
@Service
public class EventService {

    private static final Logger log = LoggerFactory.getLogger(EventService.class);

    /**
     * The most occurrences one recurring event may generate.
     *
     * <p>366 covers a full year of daily recurrence, which is the longest series
     * a school calendar plausibly needs. Anything beyond it is far more likely to
     * be a mistyped end date than an intention.
     */
    static final int MAX_OCCURRENCES = 366;

    private final EventRepository events;
    private final EventAcknowledgmentRepository acknowledgments;
    private final SchoolRepository schools;
    private final UserRepository users;

    public EventService(EventRepository events,
                        EventAcknowledgmentRepository acknowledgments,
                        SchoolRepository schools,
                        UserRepository users) {
        this.events = events;
        this.acknowledgments = acknowledgments;
        this.schools = schools;
        this.users = users;
    }

    // --- response shapes -----------------------------------------------------

    @JsonPropertyOrder({"id", "school_id", "title", "description", "type", "priority",
            "event_date", "start_time", "end_time", "location", "target_audience",
            "affected_classes", "is_recurring", "recurrence_type", "recurrence_end_date",
            "requires_acknowledgment", "is_published", "published_at", "attachments",
            "created_by", "created_by_name", "acknowledgment_count",
            "created_at", "updated_at"})
    public record EventResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("school_id") Long schoolId,
            @JsonProperty("title") String title,
            @JsonProperty("description") String description,
            @JsonProperty("type") String type,
            @JsonProperty("priority") String priority,
            @JsonProperty("event_date") LocalDate eventDate,
            @JsonProperty("start_time") LocalTime startTime,
            @JsonProperty("end_time") LocalTime endTime,
            @JsonProperty("location") String location,
            @JsonProperty("target_audience") List<String> targetAudience,
            @JsonProperty("affected_classes") List<Long> affectedClasses,
            @JsonProperty("is_recurring") boolean recurring,
            @JsonProperty("recurrence_type") String recurrenceType,
            @JsonProperty("recurrence_end_date") LocalDate recurrenceEndDate,
            @JsonProperty("requires_acknowledgment") boolean requiresAcknowledgment,
            @JsonProperty("is_published") boolean published,
            @JsonProperty("published_at") LocalDateTime publishedAt,
            @JsonProperty("attachments") List<String> attachments,
            @JsonProperty("created_by") Long createdBy,
            @JsonProperty("created_by_name") String createdByName,
            @JsonProperty("acknowledgment_count") long acknowledgmentCount,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {}

    @JsonPropertyOrder({"id", "user_id", "user_name", "user_email", "acknowledged_at", "comments"})
    public record AcknowledgmentResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("user_id") Long userId,
            @JsonProperty("user_name") String userName,
            @JsonProperty("user_email") String userEmail,
            @JsonProperty("acknowledged_at") LocalDateTime acknowledgedAt,
            @JsonProperty("comments") String comments
    ) {}

    public record EventInput(
            String title, String description, String type, String priority,
            LocalDate eventDate, LocalTime startTime, LocalTime endTime, String location,
            List<String> targetAudience, List<Long> affectedClasses,
            Boolean recurring, String recurrenceType, LocalDate recurrenceEndDate,
            Boolean requiresAcknowledgment, Boolean published, List<String> attachments
    ) {}

    // --- reading -------------------------------------------------------------

    @Transactional(readOnly = true)
    public Page<EventResponse> list(String type, String priority, String audience,
                                    LocalDate from, LocalDate to,
                                    boolean includeUnpublished, int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();

        return events.search(
                        schoolId,
                        type == null ? null : EventType.fromValue(type),
                        priority == null ? null : EventPriority.fromValue(priority),
                        from, to,
                        // The source's forAudience scope is a LIKE over the JSON.
                        audience == null ? null : "%" + audience.toLowerCase() + "%",
                        includeUnpublished,
                        PageRequest.of(page, perPage))
                .map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public EventResponse get(Long id) {
        return toResponse(load(id));
    }

    @Transactional(readOnly = true)
    public List<EventResponse> today() {
        Long schoolId = TenantContext.requireSchoolId();
        return events.findOnDate(schoolId, LocalDate.now()).stream().map(this::toResponse).toList();
    }

    /**
     * Events from today onwards.
     *
     * <p>{@code upcoming()} is {@code event_date >= today}, so an event later
     * today appears in both this list and {@link #today()}. That overlap is the
     * source's, and clients rely on it.
     */
    @Transactional(readOnly = true)
    public List<EventResponse> upcoming(String type, String priority) {
        Long schoolId = TenantContext.requireSchoolId();
        return events.findUpcoming(
                        schoolId, LocalDate.now(),
                        type == null ? null : EventType.fromValue(type),
                        priority == null ? null : EventPriority.fromValue(priority))
                .stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<EventResponse> calendar(LocalDate from, LocalDate to) {
        Long schoolId = TenantContext.requireSchoolId();

        LocalDate start = from != null ? from : LocalDate.now().withDayOfMonth(1);
        LocalDate end = to != null ? to : start.plusMonths(1).minusDays(1);

        if (end.isBefore(start)) {
            throw ApiExceptions.Validation.of("date_to", "The date to must be a date after date from.");
        }
        return events.findBetween(schoolId, start, end).stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<EventResponse> byType(String type) {
        Long schoolId = TenantContext.requireSchoolId();
        return events.findUpcoming(schoolId, LocalDate.now(), EventType.fromValue(type), null)
                .stream().map(this::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<EventResponse> unacknowledged(Long userId) {
        Long schoolId = TenantContext.requireSchoolId();
        return events.findUnacknowledgedBy(schoolId, userId).stream().map(this::toResponse).toList();
    }

    /** Counts for the statistics endpoint. */
    @Transactional(readOnly = true)
    public Map<String, Object> statistics(Long userId) {
        Long schoolId = TenantContext.requireSchoolId();
        LocalDate today = LocalDate.now();

        Map<EventType, Long> byType = new EnumMap<>(EventType.class);
        for (EventType type : EventType.values()) {
            byType.put(type, 0L);
        }
        events.countByType(schoolId).forEach(row -> byType.put(row.getKey(), row.getTotal()));

        Map<EventPriority, Long> byPriority = new EnumMap<>(EventPriority.class);
        for (EventPriority priority : EventPriority.values()) {
            byPriority.put(priority, 0L);
        }
        events.countByPriority(schoolId).forEach(row -> byPriority.put(row.getKey(), row.getTotal()));

        Map<String, Object> typeCounts = new LinkedHashMap<>();
        byType.forEach((type, count) -> typeCounts.put(type.getValue(), count));

        Map<String, Object> priorityCounts = new LinkedHashMap<>();
        byPriority.forEach((priority, count) -> priorityCounts.put(priority.getValue(), count));

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("total_events", events.countPublished(schoolId, null, null));
        payload.put("upcoming_events", events.countPublished(schoolId, today, null));
        payload.put("todays_events", (long) events.findOnDate(schoolId, today).size());
        payload.put("events_by_type", typeCounts);
        payload.put("events_by_priority", priorityCounts);
        payload.put("acknowledgment_pending", events.countUnacknowledgedBy(schoolId, userId));
        return payload;
    }

    // --- writing -------------------------------------------------------------

    /**
     * Creates an event, expanding a recurrence into further rows.
     *
     * <p>The whole series commits together: a partially created recurrence would
     * leave a calendar with holes and no way to tell which dates were missed.
     */
    @Transactional
    public EventResponse create(EventInput input, Long createdByUserId) {
        Long schoolId = TenantContext.requireSchoolId();
        School school = schools.findById(schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("School not found"));
        User creator = users.findById(createdByUserId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\User", createdByUserId));

        Event event = new Event();
        event.setSchool(school);
        event.setCreatedBy(creator);
        apply(event, input);

        if (event.isRecurring()) {
            validateRecurrence(event);
        }

        Event saved = events.save(event);

        List<LocalDate> occurrences = saved.recurrenceDates(MAX_OCCURRENCES);
        if (!occurrences.isEmpty()) {
            events.saveAll(copiesFor(saved, occurrences));
            log.info("Event {} expanded into {} additional occurrence(s)",
                    saved.getId(), occurrences.size());
        }

        return toResponse(saved);
    }

    @Transactional
    public EventResponse update(Long id, EventInput input) {
        Event event = load(id);
        apply(event, input);
        // Deliberately does not regenerate the series: the source does not either,
        // and silently rewriting every occurrence of a recurrence on an edit would
        // discard acknowledgments already collected against them.
        return toResponse(events.save(event));
    }

    @Transactional
    public void delete(Long id) {
        Event event = load(id);
        event.setDeletedAt(Instant.now());
        events.save(event);
    }

    /**
     * Copies an event onto a new date.
     *
     * <p>Backs {@code POST events/{id}/duplicate}. The copy is created unpublished
     * and non-recurring: duplicating a recurring event should not silently generate
     * a second series.
     */
    @Transactional
    public EventResponse duplicate(Long id, LocalDate newDate, Long createdByUserId) {
        Event original = load(id);
        User creator = users.findById(createdByUserId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\User", createdByUserId));

        Event copy = new Event();
        copy.setSchool(original.getSchool());
        copy.setCreatedBy(creator);
        copy.setTitle(original.getTitle());
        copy.setDescription(original.getDescription());
        copy.setType(original.getType());
        copy.setPriority(original.getPriority());
        copy.setEventDate(newDate != null ? newDate : original.getEventDate());
        copy.setStartTime(original.getStartTime());
        copy.setEndTime(original.getEndTime());
        copy.setLocation(original.getLocation());
        copy.setTargetAudience(original.getTargetAudience());
        copy.setAffectedClasses(original.getAffectedClasses());
        copy.setRequiresAcknowledgment(original.isRequiresAcknowledgment());
        copy.setAttachments(original.getAttachments());
        copy.setRecurring(false);
        copy.setPublished(false);

        return toResponse(events.save(copy));
    }

    // --- acknowledgments -----------------------------------------------------

    /**
     * Records a user's acknowledgment, or updates their comment if they already
     * acknowledged.
     *
     * <p>An upsert rather than an insert, because {@code (event_id, user_id)} is
     * unique and a second tap on the button must not 500.
     */
    @Transactional
    public AcknowledgmentResponse acknowledge(Long eventId, Long userId, String comments) {
        Event event = load(eventId);
        User user = users.findById(userId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("App\\Models\\User", userId));

        EventAcknowledgment acknowledgment = acknowledgments
                .findByEventIdAndUserId(event.getId(), userId)
                .orElseGet(() -> new EventAcknowledgment(event, user, comments));

        if (acknowledgment.getId() != null) {
            acknowledgment.setComments(comments);
            acknowledgment.setAcknowledgedAt(LocalDateTime.now());
        }

        return toResponse(acknowledgments.save(acknowledgment));
    }

    @Transactional(readOnly = true)
    public List<AcknowledgmentResponse> acknowledgmentsFor(Long eventId) {
        load(eventId);
        return acknowledgments.findByEventIdOrderByAcknowledgedAtDesc(eventId)
                .stream().map(EventService::toResponse).toList();
    }

    // --- helpers -------------------------------------------------------------

    private void apply(Event event, EventInput input) {
        if (input.title() != null) {
            event.setTitle(input.title());
        }
        if (input.description() != null) {
            event.setDescription(input.description());
        }
        if (input.type() != null) {
            event.setType(EventType.fromValue(input.type()));
        }
        if (input.priority() != null) {
            event.setPriority(EventPriority.fromValue(input.priority()));
        }
        if (input.eventDate() != null) {
            event.setEventDate(input.eventDate());
        }
        if (input.startTime() != null) {
            event.setStartTime(input.startTime());
        }
        if (input.endTime() != null) {
            event.setEndTime(input.endTime());
        }
        if (input.location() != null) {
            event.setLocation(input.location());
        }
        if (input.targetAudience() != null) {
            event.setTargetAudience(input.targetAudience());
        }
        if (input.affectedClasses() != null) {
            event.setAffectedClasses(input.affectedClasses());
        }
        if (input.attachments() != null) {
            event.setAttachments(input.attachments());
        }
        if (input.recurring() != null) {
            event.setRecurring(input.recurring());
        }
        if (input.recurrenceType() != null) {
            event.setRecurrenceType(RecurrenceType.fromValue(input.recurrenceType()));
        }
        if (input.recurrenceEndDate() != null) {
            event.setRecurrenceEndDate(input.recurrenceEndDate());
        }
        if (input.requiresAcknowledgment() != null) {
            event.setRequiresAcknowledgment(input.requiresAcknowledgment());
        }
        if (input.published() != null) {
            event.setPublished(input.published());
            if (input.published() && event.getPublishedAt() == null) {
                event.setPublishedAt(LocalDateTime.now());
            }
        } else if (event.isPublished() && event.getPublishedAt() == null) {
            // Published is the column default, so a create that never mentions it
            // still needs its timestamp.
            event.setPublishedAt(LocalDateTime.now());
        }

        if (event.getEndTime() != null && event.getStartTime() != null
                && event.getEndTime().isBefore(event.getStartTime())) {
            throw ApiExceptions.Validation.of("end_time", "The end time must be a time after start time.");
        }
    }

    /** Rejects a recurrence that would exceed {@link #MAX_OCCURRENCES} — see A30. */
    private void validateRecurrence(Event event) {
        if (event.getRecurrenceType() == null || event.getRecurrenceEndDate() == null) {
            throw ApiExceptions.Validation.of("recurrence_type",
                    "The recurrence type and recurrence end date are required for a recurring event.");
        }
        if (!event.getRecurrenceEndDate().isAfter(event.getEventDate())) {
            throw ApiExceptions.Validation.of("recurrence_end_date",
                    "The recurrence end date must be a date after event date.");
        }

        // recurrenceDates stops at the cap, so hitting it means the real series is
        // at least this long — reject rather than truncate.
        if (event.recurrenceDates(MAX_OCCURRENCES).size() >= MAX_OCCURRENCES - 1) {
            throw ApiExceptions.Validation.of("recurrence_end_date",
                    "This recurrence would create more than " + MAX_OCCURRENCES
                            + " events. Please shorten the recurrence end date.");
        }
    }

    private List<Event> copiesFor(Event original, List<LocalDate> dates) {
        List<Event> copies = new ArrayList<>(dates.size());
        for (LocalDate date : dates) {
            Event copy = new Event();
            copy.setSchool(original.getSchool());
            copy.setCreatedBy(original.getCreatedBy());
            copy.setTitle(original.getTitle());
            copy.setDescription(original.getDescription());
            copy.setType(original.getType());
            copy.setPriority(original.getPriority());
            copy.setEventDate(date);
            copy.setStartTime(original.getStartTime());
            copy.setEndTime(original.getEndTime());
            copy.setLocation(original.getLocation());
            copy.setTargetAudience(original.getTargetAudience());
            copy.setAffectedClasses(original.getAffectedClasses());
            copy.setRequiresAcknowledgment(original.isRequiresAcknowledgment());
            copy.setPublished(original.isPublished());
            copy.setPublishedAt(original.getPublishedAt());
            copy.setAttachments(original.getAttachments());
            // Each occurrence keeps the recurrence metadata, as the source's
            // toArray() copy does — but is never itself expanded, because only
            // create() expands and these are inserted directly.
            copy.setRecurring(true);
            copy.setRecurrenceType(original.getRecurrenceType());
            copy.setRecurrenceEndDate(original.getRecurrenceEndDate());
            copies.add(copy);
        }
        return copies;
    }

    private Event load(Long id) {
        Long schoolId = TenantContext.requireSchoolId();
        return events.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("App\\Models\\Event", id));
    }

    private EventResponse toResponse(Event e) {
        User creator = e.getCreatedBy();
        return new EventResponse(
                e.getId(), e.getSchool().getId(), e.getTitle(), e.getDescription(),
                e.getType() == null ? null : e.getType().getValue(),
                e.getPriority() == null ? null : e.getPriority().getValue(),
                e.getEventDate(), e.getStartTime(), e.getEndTime(), e.getLocation(),
                e.getTargetAudience(), e.getAffectedClasses(),
                e.isRecurring(),
                e.getRecurrenceType() == null ? null : e.getRecurrenceType().getValue(),
                e.getRecurrenceEndDate(),
                e.isRequiresAcknowledgment(), e.isPublished(), e.getPublishedAt(),
                e.getAttachments(),
                creator == null ? null : creator.getId(),
                creator == null ? null : creator.getName(),
                acknowledgments.countByEventId(e.getId()),
                e.getCreatedAt(), e.getUpdatedAt());
    }

    private static AcknowledgmentResponse toResponse(EventAcknowledgment a) {
        User user = a.getUser();
        return new AcknowledgmentResponse(
                a.getId(), user.getId(), user.getName(), user.getEmail(),
                a.getAcknowledgedAt(), a.getComments());
    }
}
