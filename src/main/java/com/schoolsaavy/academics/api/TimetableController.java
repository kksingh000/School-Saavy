package com.schoolsaavy.academics.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.schoolsaavy.academics.service.TimetableService;
import com.schoolsaavy.common.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * {@code /api/timetable/*} — the weekly schedule.
 *
 * <p><b>Route-order note.</b> The literal paths ({@code weekly-overview},
 * {@code filter-options}, {@code bulk/*}) are declared before {@code {id}} in the
 * PHP file. Spring prefers literals regardless, but the bulk routes are worth
 * noting: {@code bulk/create} is a POST while {@code bulk/update} and
 * {@code bulk/replace} are PUTs, which is inconsistent but preserved.
 */
@RestController
@RequestMapping("/api/timetable")
@Tag(name = "Timetable")
public class TimetableController {

    private static final String DAY_PATTERN =
            "monday|tuesday|wednesday|thursday|friday|saturday|sunday";

    private final TimetableService timetableService;

    public TimetableController(TimetableService timetableService) {
        this.timetableService = timetableService;
    }

    @GetMapping
    @Operation(summary = "Every active period for the caller's school")
    public ResponseEntity<?> index() {
        return ResponseEntity.ok(ApiResponse.success(
                timetableService.all(), "Timetable retrieved successfully"));
    }

    @GetMapping("/weekly-overview")
    @Operation(summary = "The school timetable grouped by weekday")
    public ResponseEntity<?> weeklyOverview() {
        return ResponseEntity.ok(ApiResponse.success(
                timetableService.weeklyOverview(), "Weekly overview retrieved successfully"));
    }

    @GetMapping("/filter-options")
    @Operation(summary = "Days, classes, subjects and rooms available as filters")
    public ResponseEntity<?> filterOptions() {
        return ResponseEntity.ok(ApiResponse.success(
                timetableService.filterOptions(), "Filter options retrieved successfully"));
    }

    @GetMapping("/class/{classId}")
    @Operation(summary = "A class's timetable")
    public ResponseEntity<?> classTimetable(@PathVariable Long classId) {
        return ResponseEntity.ok(ApiResponse.success(
                timetableService.forClass(classId), "Class timetable retrieved successfully"));
    }

    @GetMapping("/teacher/{teacherId}")
    @Operation(summary = "A teacher's timetable")
    public ResponseEntity<?> teacherTimetable(@PathVariable Long teacherId) {
        return ResponseEntity.ok(ApiResponse.success(
                timetableService.forTeacher(teacherId), "Teacher timetable retrieved successfully"));
    }

    @PostMapping
    @Operation(summary = "Add a period")
    public ResponseEntity<?> store(@Valid @RequestBody SlotRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                timetableService.create(request.toInput()), "Schedule created successfully"));
    }

    @PutMapping("/{id}")
    @Operation(summary = "Update a period")
    public ResponseEntity<?> update(@PathVariable Long id,
                                    @RequestBody SlotRequest request) {
        return ResponseEntity.ok(ApiResponse.success(
                timetableService.update(id, request.toInput()), "Schedule updated successfully"));
    }

    @DeleteMapping("/{id}")
    @Operation(summary = "Remove a period")
    public ResponseEntity<?> destroy(@PathVariable Long id) {
        timetableService.delete(id);
        return ResponseEntity.ok(ApiResponse.message("Schedule deleted successfully"));
    }

    /**
     * {@code POST /api/timetable/bulk/create} — all-or-nothing.
     *
     * <p>Set {@code replace_existing} to clear the class's timetable first.
     */
    @PostMapping("/bulk/create")
    @Operation(summary = "Create several periods for one class")
    public ResponseEntity<?> createBulk(@Valid @RequestBody BulkCreateRequest request) {
        var created = timetableService.createBulk(
                request.classId(),
                request.schedules().stream().map(SlotRequest::toInput).toList(),
                Boolean.TRUE.equals(request.replaceExisting()));

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("schedules", created);
        body.put("count", created.size());

        return ResponseEntity.status(HttpStatus.CREATED).body(
                ApiResponse.success(body, "Timetable created successfully"));
    }

    @PutMapping("/bulk/update")
    @Operation(summary = "Update several existing periods")
    public ResponseEntity<?> updateBulk(@Valid @RequestBody BulkUpdateRequest request) {
        // LinkedHashMap so slots are applied in the order supplied — conflict
        // errors then name the first offending slot rather than an arbitrary one.
        Map<Long, TimetableService.SlotInput> updates = new LinkedHashMap<>();
        for (BulkUpdateRequest.Entry entry : request.schedules()) {
            updates.put(entry.id(), entry.slot().toInput());
        }

        var updated = timetableService.updateBulk(request.classId(), updates);
        return ResponseEntity.ok(ApiResponse.success(updated, "Timetable updated successfully"));
    }

    @PutMapping("/bulk/replace")
    @Operation(summary = "Replace a class's timetable wholesale")
    public ResponseEntity<?> replace(@Valid @RequestBody BulkCreateRequest request) {
        var created = timetableService.replace(
                request.classId(),
                request.schedules().stream().map(SlotRequest::toInput).toList());

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("schedules", created);
        body.put("count", created.size());

        return ResponseEntity.ok(ApiResponse.success(body, "Timetable replaced successfully"));
    }

    // -------------------------------------------------------------------------
    // Request bodies
    // -------------------------------------------------------------------------

    /**
     * One period.
     *
     * <p>Times are {@code HH:mm} or {@code HH:mm:ss} — the column is {@code TIME},
     * and the source accepts both.
     */
    public record SlotRequest(
            @JsonProperty("class_id") Long classId,
            @JsonProperty("subject_id") Long subjectId,
            @JsonProperty("teacher_id") Long teacherId,

            @Pattern(regexp = DAY_PATTERN, message = "The selected day of week is invalid.")
            @JsonProperty("day_of_week") String dayOfWeek,

            @DateTimeFormat(pattern = "HH:mm[:ss]")
            @JsonProperty("start_time") LocalTime startTime,

            @DateTimeFormat(pattern = "HH:mm[:ss]")
            @JsonProperty("end_time") LocalTime endTime,

            @JsonProperty("room_number") String roomNumber,
            @JsonProperty("notes") String notes,
            @JsonProperty("is_active") Boolean active
    ) {
        TimetableService.SlotInput toInput() {
            return new TimetableService.SlotInput(classId, subjectId, teacherId, dayOfWeek,
                    startTime, endTime, roomNumber, notes, active);
        }
    }

    public record BulkCreateRequest(
            @NotNull(message = "The class id field is required.")
            @JsonProperty("class_id") Long classId,

            @NotEmpty(message = "The schedules field is required.")
            @Valid
            @JsonProperty("schedules") List<SlotRequest> schedules,

            @JsonProperty("replace_existing") Boolean replaceExisting
    ) {}

    public record BulkUpdateRequest(
            @NotNull(message = "The class id field is required.")
            @JsonProperty("class_id") Long classId,

            @NotEmpty(message = "The schedules field is required.")
            @Valid
            @JsonProperty("schedules") List<Entry> schedules
    ) {
        public record Entry(
                @NotNull(message = "The id field is required.")
                @JsonProperty("id") Long id,

                @Valid
                @JsonProperty("schedule") SlotRequest slot
        ) {}
    }
}
