package com.schoolsaavy.attendance.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.schoolsaavy.academics.domain.AcademicYear;
import com.schoolsaavy.academics.domain.ClassRoom;
import com.schoolsaavy.academics.repository.AcademicYearRepository;
import com.schoolsaavy.academics.repository.ClassRoomRepository;
import com.schoolsaavy.attendance.domain.Attendance;
import com.schoolsaavy.attendance.domain.AttendanceStatus;
import com.schoolsaavy.attendance.event.AttendanceEvents;
import com.schoolsaavy.attendance.repository.AttendanceRepository;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.domain.Student;
import com.schoolsaavy.identity.domain.User;
import com.schoolsaavy.identity.repository.SchoolRepository;
import com.schoolsaavy.identity.repository.StudentRepository;
import com.schoolsaavy.identity.repository.UserRepository;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Attendance marking and reporting — counterpart of
 * {@code App\Services\AttendanceService}.
 *
 * <h2>Marking is an upsert</h2>
 * The unique key is {@code (student_id, date)}, so re-marking a student for a date
 * updates the existing row rather than adding one. The bulk path loads the day's
 * existing rows in a single query and decides insert-versus-update in memory —
 * the source uses Eloquent's {@code upsert()} for the same effect.
 *
 * <h2>Events fire after commit</h2>
 * The source deliberately collects events during the transaction and fires them
 * <em>after</em> {@code DB::commit()}, so a rolled-back marking notifies nobody.
 * Publishing through Spring's event bus with
 * {@code @TransactionalEventListener(AFTER_COMMIT)} on the listener side
 * reproduces that ordering.
 */
@Service
public class AttendanceService {

    private final AttendanceRepository attendanceRepository;
    private final ClassRoomRepository classRepository;
    private final StudentRepository studentRepository;
    private final SchoolRepository schoolRepository;
    private final UserRepository userRepository;
    private final AcademicYearRepository academicYearRepository;
    private final ApplicationEventPublisher events;

    public AttendanceService(AttendanceRepository attendanceRepository,
                             ClassRoomRepository classRepository,
                             StudentRepository studentRepository,
                             SchoolRepository schoolRepository,
                             UserRepository userRepository,
                             AcademicYearRepository academicYearRepository,
                             ApplicationEventPublisher events) {
        this.attendanceRepository = attendanceRepository;
        this.classRepository = classRepository;
        this.studentRepository = studentRepository;
        this.schoolRepository = schoolRepository;
        this.userRepository = userRepository;
        this.academicYearRepository = academicYearRepository;
        this.events = events;
    }

    /** {@code AttendanceResource}. */
    @JsonPropertyOrder({"id", "school_id", "class_id", "student_id", "student_name",
            "admission_number", "date", "status", "check_in_time", "check_out_time",
            "remarks", "marked_by"})
    public record AttendanceResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("school_id") Long schoolId,
            @JsonProperty("class_id") Long classId,
            @JsonProperty("student_id") Long studentId,
            @JsonProperty("student_name") String studentName,
            @JsonProperty("admission_number") String admissionNumber,
            @JsonProperty("date") LocalDate date,
            @JsonProperty("status") String status,
            @JsonProperty("check_in_time") LocalTime checkInTime,
            @JsonProperty("check_out_time") LocalTime checkOutTime,
            @JsonProperty("remarks") String remarks,
            @JsonProperty("marked_by") Long markedBy
    ) {}

    /** One student's entry in a marking request. */
    public record MarkEntry(
            Long studentId,
            String status,
            String remarks,
            LocalTime checkInTime,
            LocalTime checkOutTime
    ) {}

    // -------------------------------------------------------------------------
    // Marking
    // -------------------------------------------------------------------------

    /** Marks one student for one date. */
    @Transactional
    public AttendanceResponse markSingle(Long classId, LocalDate date, MarkEntry entry) {
        Context ctx = context(classId);

        Student student = requireStudent(entry.studentId(), ctx.school().getId());
        Attendance record = upsert(ctx, student, date, entry);

        publishFor(record, ctx.school().getId());
        return toResponse(record);
    }

    /**
     * Marks a whole class for one date.
     *
     * <p>All-or-nothing: the transaction covers every entry, and events are
     * published only once it commits.
     */
    @Transactional
    public List<AttendanceResponse> markBulk(Long classId, LocalDate date, List<MarkEntry> entries) {
        if (entries == null || entries.isEmpty()) {
            throw ApiExceptions.Validation.of("attendances", "The attendances field is required.");
        }

        Context ctx = context(classId);
        List<Long> studentIds = entries.stream().map(MarkEntry::studentId).toList();

        // One query for the students, one for the day's existing rows — the whole
        // point of the source's bulk path is avoiding N round-trips per class.
        Map<Long, Student> students = studentRepository.findAllById(studentIds).stream()
                .filter(s -> s.getSchool().getId().equals(ctx.school().getId()))
                .collect(Collectors.toMap(Student::getId, Function.identity()));

        if (students.size() != studentIds.stream().distinct().count()) {
            throw new ApiExceptions.BusinessRule("Some students do not belong to your school");
        }

        Map<Long, Attendance> existing = attendanceRepository
                .findForStudentsOnDate(ctx.school().getId(), date, studentIds).stream()
                .collect(Collectors.toMap(a -> a.getStudent().getId(), Function.identity()));

        List<Attendance> saved = new ArrayList<>(entries.size());
        for (MarkEntry entry : entries) {
            Student student = students.get(entry.studentId());
            saved.add(upsert(ctx, student, date, entry, existing.get(entry.studentId())));
        }

        saved.forEach(record -> publishFor(record, ctx.school().getId()));
        return saved.stream().map(AttendanceService::toResponse).toList();
    }

    // -------------------------------------------------------------------------
    // Reporting
    // -------------------------------------------------------------------------

    /** A class's register for one day. */
    @Transactional(readOnly = true)
    public Map<String, Object> classAttendanceByDate(Long classId, LocalDate date) {
        Long schoolId = TenantContext.requireSchoolId();

        List<Attendance> records = attendanceRepository
                .findBySchoolIdAndClassRoomIdAndDateOrderByStudentIdAsc(schoolId, classId, date);

        Map<String, Long> tallies = tallyByStatus(
                attendanceRepository.countByStatusForClassOnDate(schoolId, classId, date));

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("class_id", classId);
        payload.put("date", date);
        payload.put("summary", tallies);
        payload.put("records", records.stream().map(AttendanceService::toResponse).toList());
        return payload;
    }

    /** A class's attendance across a date range, grouped by date. */
    @Transactional(readOnly = true)
    public Map<String, Object> classReport(Long classId, LocalDate from, LocalDate to) {
        Long schoolId = TenantContext.requireSchoolId();
        requireRange(from, to);

        List<Attendance> records = attendanceRepository
                .findBySchoolIdAndClassRoomIdAndDateBetweenOrderByDateAsc(schoolId, classId, from, to);

        // The source groups by [date][status]; reproduced with a nested map so the
        // JSON shape matches.
        Map<String, Map<String, List<AttendanceResponse>>> byDate = new LinkedHashMap<>();
        for (Attendance record : records) {
            byDate.computeIfAbsent(record.getDate().toString(), k -> new LinkedHashMap<>())
                    .computeIfAbsent(record.getStatus().getValue(), k -> new ArrayList<>())
                    .add(toResponse(record));
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("class_id", classId);
        payload.put("from", from);
        payload.put("to", to);
        payload.put("attendance", byDate);
        return payload;
    }

    /** One student's attendance across a range, grouped by status, with the percentage. */
    @Transactional(readOnly = true)
    public Map<String, Object> studentReport(Long studentId, LocalDate from, LocalDate to) {
        Long schoolId = TenantContext.requireSchoolId();
        requireRange(from, to);

        List<Attendance> records = attendanceRepository
                .findBySchoolIdAndStudentIdAndDateBetweenOrderByDateAsc(schoolId, studentId, from, to);

        Map<String, List<AttendanceResponse>> byStatus = new LinkedHashMap<>();
        for (Attendance record : records) {
            byStatus.computeIfAbsent(record.getStatus().getValue(), k -> new ArrayList<>())
                    .add(toResponse(record));
        }

        long total = records.size();
        long attended = records.stream().filter(r -> r.getStatus().countsAsPresent()).count();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("student_id", studentId);
        payload.put("from", from);
        payload.put("to", to);
        payload.put("total_days", total);
        payload.put("present_days", attended);
        payload.put("attendance_percentage", percentage(attended, total));
        payload.put("attendance", byStatus);
        return payload;
    }

    /**
     * The attendance percentage for a student over a window.
     *
     * <p>Only {@code present} and {@code late} count as attended; {@code excused}
     * and {@code leave} count against the percentage. That is how the promotion
     * engine and the low-attendance check both read it.
     */
    @Transactional(readOnly = true)
    public BigDecimal attendancePercentage(Long studentId, LocalDate from, LocalDate to) {
        Long schoolId = TenantContext.requireSchoolId();

        long total = 0;
        long attended = 0;
        for (AttendanceRepository.StatusCount row :
                attendanceRepository.countByStatusForStudent(schoolId, studentId, from, to)) {
            total += row.getTotal();
            if (row.getStatus().countsAsPresent()) {
                attended += row.getTotal();
            }
        }
        return percentage(attended, total);
    }

    // -------------------------------------------------------------------------

    /** Resolved per-request context: school, class and current academic year. */
    private record Context(School school, ClassRoom classRoom, AcademicYear academicYear, User actor) {}

    private Context context(Long classId) {
        Long schoolId = TenantContext.requireSchoolId();

        School school = schoolRepository.findById(schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("School not found"));

        ClassRoom classRoom = classRepository.findByIdAndSchoolId(classId, schoolId)
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "class_id", "The selected class id is invalid."));

        // Stamped onto new rows so reporting can scope by year; nullable, matching
        // the column and the rows that predate it.
        AcademicYear year = academicYearRepository.findCurrentActiveForSchool(schoolId).orElse(null);

        Long userId = TenantContext.userId();
        User actor = userId == null ? null : userRepository.findById(userId).orElse(null);
        if (actor == null) {
            // marked_by is NOT NULL; without an actor the insert would fail with a
            // constraint error rather than something a caller can act on.
            throw new ApiExceptions.Unauthenticated("Authentication required to mark attendance.");
        }

        return new Context(school, classRoom, year, actor);
    }

    private Attendance upsert(Context ctx, Student student, LocalDate date, MarkEntry entry) {
        return upsert(ctx, student, date, entry,
                attendanceRepository.findByStudentIdAndDate(student.getId(), date).orElse(null));
    }

    private Attendance upsert(Context ctx, Student student, LocalDate date,
                              MarkEntry entry, Attendance existing) {
        Attendance record = existing != null ? existing : new Attendance();

        record.setSchool(ctx.school());
        record.setClassRoom(ctx.classRoom());
        record.setStudent(student);
        record.setDate(date);
        record.setStatus(AttendanceStatus.fromValue(entry.status()));
        record.setRemarks(entry.remarks());
        record.setMarkedBy(ctx.actor());

        if (entry.checkInTime() != null) {
            record.setCheckInTime(entry.checkInTime());
        }
        if (entry.checkOutTime() != null) {
            record.setCheckOutTime(entry.checkOutTime());
        }
        // Only stamp the year on new rows; re-marking must not rewrite the year an
        // existing record was filed under.
        if (existing == null) {
            record.setAcademicYear(ctx.academicYear());
        }

        return attendanceRepository.save(record);
    }

    /** Publishes an event for absent/late only, matching {@code fireAttendanceEvent}. */
    private void publishFor(Attendance record, Long schoolId) {
        if (!record.getStatus().isNotifiable()) {
            return;
        }

        if (record.getStatus() == AttendanceStatus.ABSENT) {
            events.publishEvent(new AttendanceEvents.StudentMarkedAbsent(
                    schoolId, record.getStudent().getId(), record.getId(),
                    record.getClassRoom().getId(), record.getDate()));
        } else {
            events.publishEvent(new AttendanceEvents.StudentMarkedLate(
                    schoolId, record.getStudent().getId(), record.getId(),
                    record.getClassRoom().getId(), record.getDate(), record.getCheckInTime()));
        }
    }

    private Student requireStudent(Long studentId, Long schoolId) {
        Student student = studentRepository.findById(studentId)
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "student_id", "The selected student id is invalid."));
        if (!student.getSchool().getId().equals(schoolId)) {
            throw ApiExceptions.Validation.of("student_id", "The selected student id is invalid.");
        }
        return student;
    }

    private static void requireRange(LocalDate from, LocalDate to) {
        if (from == null || to == null) {
            throw ApiExceptions.Validation.of("start_date", "The date range is required.");
        }
        if (from.isAfter(to)) {
            throw ApiExceptions.Validation.of("end_date",
                    "The end date field must be after or equal to the start date.");
        }
    }

    /**
     * Percentage to two places; 0 when there are no records, not a divide-by-zero.
     *
     * <p>Public because it is the single definition of how an attendance
     * percentage is computed — the low-attendance sweep and, from Module 9, the
     * promotion engine both read it. Two implementations would drift.
     */
    public static BigDecimal percentage(long attended, long total) {
        if (total <= 0) {
            return BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP);
        }
        return BigDecimal.valueOf(attended)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(total), 2, RoundingMode.HALF_UP);
    }

    private static Map<String, Long> tallyByStatus(List<AttendanceRepository.StatusCount> rows) {
        // Seed every status so the summary shape is stable even when a status is
        // unused on that day.
        Map<String, Long> tallies = new LinkedHashMap<>();
        for (AttendanceStatus status : AttendanceStatus.values()) {
            tallies.put(status.getValue(), 0L);
        }
        for (AttendanceRepository.StatusCount row : rows) {
            tallies.put(row.getStatus().getValue(), row.getTotal());
        }
        return tallies;
    }

    private static AttendanceResponse toResponse(Attendance a) {
        Student s = a.getStudent();
        return new AttendanceResponse(
                a.getId(),
                a.getSchool().getId(),
                a.getClassRoom().getId(),
                s.getId(),
                s.getFullName(),
                s.getAdmissionNumber(),
                a.getDate(),
                a.getStatus() == null ? null : a.getStatus().getValue(),
                a.getCheckInTime(),
                a.getCheckOutTime(),
                a.getRemarks(),
                a.getMarkedBy() == null ? null : a.getMarkedBy().getId());
    }
}
