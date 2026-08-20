package com.schoolsaavy.attendance.api;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.schoolsaavy.attendance.service.AttendanceService;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/**
 * {@code /api/attendance/*}.
 *
 * <p>The same handlers back the {@code /api/teacher/attendance/*} group in the PHP
 * route files; those are registered by {@link TeacherAttendanceController} so both
 * paths stay available without duplicating logic.
 */
@RestController
@RequestMapping("/api/attendance")
@Tag(name = "Attendance")
public class AttendanceController {

    static final String STATUS_PATTERN = "present|absent|late|excused|leave";

    private final AttendanceService attendanceService;

    public AttendanceController(AttendanceService attendanceService) {
        this.attendanceService = attendanceService;
    }

    @PostMapping
    @Operation(summary = "Mark one student for one date")
    public ResponseEntity<?> markSingle(@Valid @RequestBody SingleRequest request) {
        var saved = attendanceService.markSingle(
                request.classId(), request.date(), request.toEntry());

        return ResponseEntity.status(HttpStatus.CREATED).body(
                ApiResponse.success(saved, "Attendance marked successfully"));
    }

    @PostMapping("/bulk")
    @Operation(summary = "Mark a whole class for one date")
    public ResponseEntity<?> markBulk(@Valid @RequestBody BulkRequest request) {
        var saved = attendanceService.markBulk(
                request.classId(),
                request.date(),
                request.attendances().stream().map(EntryRequest::toEntry).toList());

        return ResponseEntity.ok(ApiResponse.success(saved, "Attendance marked successfully"));
    }

    @GetMapping("/class/{classId}/date")
    @Operation(summary = "A class's register for one day")
    public ResponseEntity<?> classByDate(
            @PathVariable Long classId,
            @RequestParam("date") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate date) {

        return ResponseEntity.ok(ApiResponse.success(
                attendanceService.classAttendanceByDate(classId, date),
                "Attendance retrieved successfully"));
    }

    @GetMapping("/class/{classId}/report")
    @Operation(summary = "A class's attendance across a date range")
    public ResponseEntity<?> classReport(
            @PathVariable Long classId,
            @RequestParam("start_date") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam("end_date") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {

        return ResponseEntity.ok(ApiResponse.success(
                attendanceService.classReport(classId, from, to),
                "Attendance report retrieved successfully"));
    }

    @GetMapping("/student/{studentId}/report")
    @Operation(summary = "One student's attendance across a date range")
    public ResponseEntity<?> studentReport(
            @PathVariable Long studentId,
            @RequestParam("start_date") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
            @RequestParam("end_date") @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {

        return ResponseEntity.ok(ApiResponse.success(
                attendanceService.studentReport(studentId, from, to),
                "Attendance report retrieved successfully"));
    }

    // -------------------------------------------------------------------------
    // Request bodies
    // -------------------------------------------------------------------------

    /** One student's status within a marking request. */
    public record EntryRequest(
            @NotNull(message = "The student id field is required.")
            @JsonProperty("student_id") Long studentId,

            @NotNull(message = "The status field is required.")
            @Pattern(regexp = STATUS_PATTERN, message = "The selected status is invalid.")
            @JsonProperty("status") String status,

            @JsonProperty("remarks") String remarks,

            @DateTimeFormat(pattern = "HH:mm[:ss]")
            @JsonProperty("check_in_time") LocalTime checkInTime,

            @DateTimeFormat(pattern = "HH:mm[:ss]")
            @JsonProperty("check_out_time") LocalTime checkOutTime
    ) {
        AttendanceService.MarkEntry toEntry() {
            return new AttendanceService.MarkEntry(
                    studentId, status, remarks, checkInTime, checkOutTime);
        }
    }

    public record SingleRequest(
            @NotNull(message = "The class id field is required.")
            @JsonProperty("class_id") Long classId,

            @NotNull(message = "The date field is required.")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            @JsonProperty("date") LocalDate date,

            @NotNull(message = "The student id field is required.")
            @JsonProperty("student_id") Long studentId,

            @NotNull(message = "The status field is required.")
            @Pattern(regexp = STATUS_PATTERN, message = "The selected status is invalid.")
            @JsonProperty("status") String status,

            @JsonProperty("remarks") String remarks,

            @DateTimeFormat(pattern = "HH:mm[:ss]")
            @JsonProperty("check_in_time") LocalTime checkInTime,

            @DateTimeFormat(pattern = "HH:mm[:ss]")
            @JsonProperty("check_out_time") LocalTime checkOutTime
    ) {
        AttendanceService.MarkEntry toEntry() {
            return new AttendanceService.MarkEntry(
                    studentId, status, remarks, checkInTime, checkOutTime);
        }
    }

    public record BulkRequest(
            @NotNull(message = "The class id field is required.")
            @JsonProperty("class_id") Long classId,

            @NotNull(message = "The date field is required.")
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE)
            @JsonProperty("date") LocalDate date,

            @NotEmpty(message = "The attendances field is required.")
            @Valid
            @JsonProperty("attendances") List<EntryRequest> attendances
    ) {}
}
