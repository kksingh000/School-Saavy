package com.schoolsaavy.academics.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.schoolsaavy.academics.domain.ClassRoom;
import com.schoolsaavy.academics.domain.ClassSchedule;
import com.schoolsaavy.academics.domain.Subject;
import com.schoolsaavy.academics.domain.Weekday;
import com.schoolsaavy.academics.repository.ClassRoomRepository;
import com.schoolsaavy.academics.repository.ClassScheduleRepository;
import com.schoolsaavy.academics.repository.SubjectRepository;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.domain.Teacher;
import com.schoolsaavy.identity.repository.SchoolRepository;
import com.schoolsaavy.identity.repository.TeacherRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The weekly timetable — counterpart of {@code App\Services\TimetableService}.
 *
 * <h2>Conflict rules</h2>
 * A slot is rejected when it overlaps an active period for either
 * <b>the same teacher</b> or <b>the same class</b> on that weekday. Overlap is
 * half-open, so back-to-back periods are legal.
 *
 * <p>Note what is <em>not</em> checked, matching the source: <b>room</b> collisions
 * are allowed. Two classes can be timetabled into the same {@code room_number} at
 * the same time and nothing objects. Flagged rather than fixed — adding the rule
 * would start rejecting timetables that schools currently save.
 */
@Service
public class TimetableService {

    static final String TEACHER_CONFLICT = "Teacher schedule conflict detected for this time slot";
    static final String CLASS_CONFLICT = "Class schedule conflict detected for this time slot";

    private final ClassScheduleRepository scheduleRepository;
    private final ClassRoomRepository classRepository;
    private final SubjectRepository subjectRepository;
    private final TeacherRepository teacherRepository;
    private final SchoolRepository schoolRepository;

    public TimetableService(ClassScheduleRepository scheduleRepository,
                            ClassRoomRepository classRepository,
                            SubjectRepository subjectRepository,
                            TeacherRepository teacherRepository,
                            SchoolRepository schoolRepository) {
        this.scheduleRepository = scheduleRepository;
        this.classRepository = classRepository;
        this.subjectRepository = subjectRepository;
        this.teacherRepository = teacherRepository;
        this.schoolRepository = schoolRepository;
    }

    /** {@code TimetableResource}. */
    @JsonPropertyOrder({"id", "school_id", "class_id", "class_name", "subject_id",
            "subject_name", "subject_code", "teacher_id", "teacher_name",
            "day_of_week", "start_time", "end_time", "room_number", "notes", "is_active"})
    public record ScheduleResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("school_id") Long schoolId,
            @JsonProperty("class_id") Long classId,
            @JsonProperty("class_name") String className,
            @JsonProperty("subject_id") Long subjectId,
            @JsonProperty("subject_name") String subjectName,
            @JsonProperty("subject_code") String subjectCode,
            @JsonProperty("teacher_id") Long teacherId,
            @JsonProperty("teacher_name") String teacherName,
            @JsonProperty("day_of_week") String dayOfWeek,
            @JsonProperty("start_time") LocalTime startTime,
            @JsonProperty("end_time") LocalTime endTime,
            @JsonProperty("room_number") String roomNumber,
            @JsonProperty("notes") String notes,
            @JsonProperty("is_active") boolean active
    ) {}

    /** Fields accepted for one slot. */
    public record SlotInput(
            Long classId,
            Long subjectId,
            Long teacherId,
            String dayOfWeek,
            LocalTime startTime,
            LocalTime endTime,
            String roomNumber,
            String notes,
            Boolean active
    ) {}

    // -------------------------------------------------------------------------
    // Reads
    // -------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public List<ScheduleResponse> all() {
        Long schoolId = TenantContext.requireSchoolId();
        return scheduleRepository.findBySchoolIdAndActiveTrueOrderByDayOfWeekAscStartTimeAsc(schoolId)
                .stream().map(TimetableService::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<ScheduleResponse> forClass(Long classId) {
        Long schoolId = TenantContext.requireSchoolId();
        return scheduleRepository
                .findBySchoolIdAndClassRoomIdAndActiveTrueOrderByDayOfWeekAscStartTimeAsc(schoolId, classId)
                .stream().map(TimetableService::toResponse).toList();
    }

    @Transactional(readOnly = true)
    public List<ScheduleResponse> forTeacher(Long teacherId) {
        Long schoolId = TenantContext.requireSchoolId();
        return scheduleRepository
                .findBySchoolIdAndTeacherIdAndActiveTrueOrderByDayOfWeekAscStartTimeAsc(schoolId, teacherId)
                .stream().map(TimetableService::toResponse).toList();
    }

    /** The whole school's timetable, grouped by weekday. */
    @Transactional(readOnly = true)
    public Map<String, List<ScheduleResponse>> weeklyOverview() {
        Map<String, List<ScheduleResponse>> byDay = new LinkedHashMap<>();
        // Seed every weekday so the response shape is stable even for empty days.
        for (Weekday day : Weekday.values()) {
            byDay.put(day.getValue(), new ArrayList<>());
        }
        for (ScheduleResponse slot : all()) {
            byDay.computeIfAbsent(slot.dayOfWeek(), k -> new ArrayList<>()).add(slot);
        }
        return byDay;
    }

    /** Values the timetable UI offers as filters. */
    @Transactional(readOnly = true)
    public Map<String, Object> filterOptions() {
        Long schoolId = TenantContext.requireSchoolId();

        Map<String, Object> options = new LinkedHashMap<>();
        options.put("days", java.util.Arrays.stream(Weekday.values()).map(Weekday::getValue).toList());
        options.put("classes", classRepository
                .findBySchoolIdAndActiveTrueOrderByGradeLevelAscNameAsc(schoolId).stream()
                .map(c -> Map.of("id", c.getId(), "name", c.getDisplayName()))
                .toList());
        options.put("subjects", subjectRepository
                .findBySchoolIdAndActiveTrueOrderByNameAsc(schoolId).stream()
                .map(s -> Map.of("id", s.getId(), "name", s.getName(), "code", s.getCode()))
                .toList());
        options.put("rooms", scheduleRepository.findDistinctRoomNumbers(schoolId));
        return options;
    }

    // -------------------------------------------------------------------------
    // Writes
    // -------------------------------------------------------------------------

    @Transactional
    public ScheduleResponse create(SlotInput input) {
        Long schoolId = TenantContext.requireSchoolId();
        ClassSchedule slot = build(new ClassSchedule(), input, schoolId);
        validateConflicts(slot, null);
        return toResponse(scheduleRepository.save(slot));
    }

    @Transactional
    public ScheduleResponse update(Long id, SlotInput input) {
        Long schoolId = TenantContext.requireSchoolId();
        ClassSchedule slot = scheduleRepository.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\ClassSchedule", id));

        applyPartial(slot, input, schoolId);
        validateConflicts(slot, id);
        return toResponse(scheduleRepository.save(slot));
    }

    @Transactional
    public void delete(Long id) {
        Long schoolId = TenantContext.requireSchoolId();
        ClassSchedule slot = scheduleRepository.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\ClassSchedule", id));
        scheduleRepository.delete(slot);
    }

    /**
     * Creates several slots for one class in a single transaction.
     *
     * <p>All-or-nothing: if any slot conflicts, the whole batch rolls back. Each
     * candidate is validated against those already persisted in this transaction,
     * so a batch cannot conflict with itself.
     */
    @Transactional
    public List<ScheduleResponse> createBulk(Long classId, List<SlotInput> slots, boolean replaceExisting) {
        Long schoolId = TenantContext.requireSchoolId();
        requireClass(classId, schoolId);

        if (replaceExisting) {
            scheduleRepository.deleteByClassRoomId(classId);
            // Flush the deletes before the conflict checks below, or they would
            // still see the rows this call just removed.
            scheduleRepository.flush();
        }

        List<ScheduleResponse> created = new ArrayList<>(slots.size());
        for (SlotInput input : slots) {
            SlotInput scoped = withClassId(input, classId);
            ClassSchedule slot = build(new ClassSchedule(), scoped, schoolId);
            validateConflicts(slot, null);
            created.add(toResponse(scheduleRepository.saveAndFlush(slot)));
        }
        return created;
    }

    /** Replaces a class's timetable wholesale. */
    @Transactional
    public List<ScheduleResponse> replace(Long classId, List<SlotInput> slots) {
        return createBulk(classId, slots, true);
    }

    /** Updates several existing slots, each identified by id. */
    @Transactional
    public List<ScheduleResponse> updateBulk(Long classId, Map<Long, SlotInput> updates) {
        Long schoolId = TenantContext.requireSchoolId();
        requireClass(classId, schoolId);

        List<ScheduleResponse> updated = new ArrayList<>(updates.size());
        for (Map.Entry<Long, SlotInput> entry : updates.entrySet()) {
            ClassSchedule slot = scheduleRepository.findByIdAndSchoolId(entry.getKey(), schoolId)
                    .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                            "App\\Models\\ClassSchedule", entry.getKey()));

            if (!slot.getClassRoom().getId().equals(classId)) {
                throw ApiExceptions.Validation.of("schedules",
                        "Schedule " + entry.getKey() + " does not belong to this class.");
            }

            applyPartial(slot, entry.getValue(), schoolId);
            validateConflicts(slot, slot.getId());
            updated.add(toResponse(scheduleRepository.saveAndFlush(slot)));
        }
        return updated;
    }

    // -------------------------------------------------------------------------

    /**
     * Rejects a slot that clashes with the teacher's or the class's timetable.
     *
     * <p>Teacher conflicts are checked first, matching the source's message order.
     */
    private void validateConflicts(ClassSchedule slot, Long excludeId) {
        if (!slot.getStartTime().isBefore(slot.getEndTime())) {
            throw ApiExceptions.Validation.of("end_time",
                    "The end time field must be after the start time.");
        }

        boolean teacherClash = !scheduleRepository.findTeacherConflicts(
                slot.getTeacher().getId(), slot.getDayOfWeek(),
                slot.getStartTime(), slot.getEndTime(), excludeId).isEmpty();

        if (teacherClash) {
            throw new ApiExceptions.BusinessRule(TEACHER_CONFLICT);
        }

        boolean classClash = !scheduleRepository.findClassConflicts(
                slot.getClassRoom().getId(), slot.getDayOfWeek(),
                slot.getStartTime(), slot.getEndTime(), excludeId).isEmpty();

        if (classClash) {
            throw new ApiExceptions.BusinessRule(CLASS_CONFLICT);
        }
    }

    private ClassSchedule build(ClassSchedule slot, SlotInput input, Long schoolId) {
        School school = schoolRepository.findById(schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("School not found"));

        slot.setSchool(school);
        slot.setClassRoom(requireClass(input.classId(), schoolId));
        slot.setSubject(requireSubject(input.subjectId(), schoolId));
        slot.setTeacher(requireTeacher(input.teacherId(), schoolId));
        slot.setDayOfWeek(Weekday.fromValue(input.dayOfWeek()));
        slot.setStartTime(input.startTime());
        slot.setEndTime(input.endTime());
        slot.setRoomNumber(input.roomNumber());
        slot.setNotes(input.notes());
        slot.setActive(input.active() == null || input.active());
        return slot;
    }

    /** Applies only the fields present in the input, leaving the rest alone. */
    private void applyPartial(ClassSchedule slot, SlotInput input, Long schoolId) {
        if (input.classId() != null) {
            slot.setClassRoom(requireClass(input.classId(), schoolId));
        }
        if (input.subjectId() != null) {
            slot.setSubject(requireSubject(input.subjectId(), schoolId));
        }
        if (input.teacherId() != null) {
            slot.setTeacher(requireTeacher(input.teacherId(), schoolId));
        }
        if (input.dayOfWeek() != null) {
            slot.setDayOfWeek(Weekday.fromValue(input.dayOfWeek()));
        }
        if (input.startTime() != null) {
            slot.setStartTime(input.startTime());
        }
        if (input.endTime() != null) {
            slot.setEndTime(input.endTime());
        }
        if (input.roomNumber() != null) {
            slot.setRoomNumber(input.roomNumber());
        }
        if (input.notes() != null) {
            slot.setNotes(input.notes());
        }
        if (input.active() != null) {
            slot.setActive(input.active());
        }
    }

    private static SlotInput withClassId(SlotInput input, Long classId) {
        return new SlotInput(classId, input.subjectId(), input.teacherId(), input.dayOfWeek(),
                input.startTime(), input.endTime(), input.roomNumber(), input.notes(), input.active());
    }

    private ClassRoom requireClass(Long classId, Long schoolId) {
        return classRepository.findByIdAndSchoolId(classId, schoolId)
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "class_id", "The selected class id is invalid."));
    }

    private Subject requireSubject(Long subjectId, Long schoolId) {
        return subjectRepository.findByIdAndSchoolId(subjectId, schoolId)
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "subject_id", "The selected subject id is invalid."));
    }

    private Teacher requireTeacher(Long teacherId, Long schoolId) {
        Teacher teacher = teacherRepository.findById(teacherId)
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "teacher_id", "The selected teacher id is invalid."));
        if (!teacher.getSchool().getId().equals(schoolId)) {
            throw ApiExceptions.Validation.of("teacher_id", "The selected teacher id is invalid.");
        }
        return teacher;
    }

    private static ScheduleResponse toResponse(ClassSchedule s) {
        Teacher teacher = s.getTeacher();
        return new ScheduleResponse(
                s.getId(),
                s.getSchool().getId(),
                s.getClassRoom().getId(),
                s.getClassRoom().getDisplayName(),
                s.getSubject().getId(),
                s.getSubject().getName(),
                s.getSubject().getCode(),
                teacher.getId(),
                teacher.getUser() == null ? null : teacher.getUser().getName(),
                s.getDayOfWeek() == null ? null : s.getDayOfWeek().getValue(),
                s.getStartTime(),
                s.getEndTime(),
                s.getRoomNumber(),
                s.getNotes(),
                s.isActive());
    }
}
