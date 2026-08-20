package com.schoolsaavy.attendance.api;

import com.schoolsaavy.attendance.service.AttendanceService;
import com.schoolsaavy.common.security.Roles;
import com.schoolsaavy.common.web.ApiResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;

/**
 * {@code /api/teacher/attendance/*} — the teacher-scoped mirror of
 * {@link AttendanceController}.
 *
 * <p>The PHP declares these four routes separately in {@code routes/teacher.php},
 * pointing at the same controller methods. They are duplicated here rather than
 * aliased because the two groups carry <em>different authorization</em>: this one
 * sits behind the teacher role guard.
 *
 * <p><b>This group is why D-005 matters.</b> The source declares
 * {@code user.type:teacher,admin}, which {@code CheckUserType} compares with a
 * strict {@code !==} against a single string — so <b>every one of these endpoints
 * returns 403 today</b>. {@link Roles#TEACHER_OR_SCHOOL_ADMIN} implements the
 * evident intent.
 */
@RestController
@RequestMapping("/api/teacher/attendance")
@Tag(name = "Attendance (teacher)")
@PreAuthorize(Roles.TEACHER_OR_SCHOOL_ADMIN)
public class TeacherAttendanceController {

    private final AttendanceService attendanceService;

    public TeacherAttendanceController(AttendanceService attendanceService) {
        this.attendanceService = attendanceService;
    }

    @PostMapping
    @Operation(summary = "Mark one student for one date")
    public ResponseEntity<?> markSingle(
            @Valid @RequestBody AttendanceController.SingleRequest request) {

        var saved = attendanceService.markSingle(
                request.classId(), request.date(), request.toEntry());

        return ResponseEntity.status(HttpStatus.CREATED).body(
                ApiResponse.success(saved, "Attendance marked successfully"));
    }

    @PostMapping("/bulk")
    @Operation(summary = "Mark a whole class for one date")
    public ResponseEntity<?> markBulk(
            @Valid @RequestBody AttendanceController.BulkRequest request) {

        var saved = attendanceService.markBulk(
                request.classId(),
                request.date(),
                request.attendances().stream()
                        .map(AttendanceController.EntryRequest::toEntry)
                        .toList());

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
}
