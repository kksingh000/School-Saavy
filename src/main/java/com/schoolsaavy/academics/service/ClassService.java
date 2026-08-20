package com.schoolsaavy.academics.service;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.schoolsaavy.academics.domain.ClassRoom;
import com.schoolsaavy.academics.domain.ClassStudent;
import com.schoolsaavy.academics.domain.ClassSubject;
import com.schoolsaavy.academics.domain.Subject;
import com.schoolsaavy.academics.repository.ClassRoomRepository;
import com.schoolsaavy.academics.repository.ClassStudentRepository;
import com.schoolsaavy.academics.repository.ClassSubjectRepository;
import com.schoolsaavy.academics.repository.SubjectRepository;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.domain.Student;
import com.schoolsaavy.identity.domain.Teacher;
import com.schoolsaavy.identity.repository.SchoolRepository;
import com.schoolsaavy.identity.repository.StudentRepository;
import com.schoolsaavy.identity.repository.TeacherRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Classes, enrolment and subject assignment — counterpart of
 * {@code App\Services\ClassService}.
 */
@Service
public class ClassService {

    private final ClassRoomRepository classRepository;
    private final ClassStudentRepository enrollmentRepository;
    private final ClassSubjectRepository classSubjectRepository;
    private final SubjectRepository subjectRepository;
    private final StudentRepository studentRepository;
    private final TeacherRepository teacherRepository;
    private final SchoolRepository schoolRepository;

    public ClassService(ClassRoomRepository classRepository,
                        ClassStudentRepository enrollmentRepository,
                        ClassSubjectRepository classSubjectRepository,
                        SubjectRepository subjectRepository,
                        StudentRepository studentRepository,
                        TeacherRepository teacherRepository,
                        SchoolRepository schoolRepository) {
        this.classRepository = classRepository;
        this.enrollmentRepository = enrollmentRepository;
        this.classSubjectRepository = classSubjectRepository;
        this.subjectRepository = subjectRepository;
        this.studentRepository = studentRepository;
        this.teacherRepository = teacherRepository;
        this.schoolRepository = schoolRepository;
    }

    /** {@code ClassResource}. */
    @JsonPropertyOrder({"id", "school_id", "name", "section", "display_name", "grade_level",
            "capacity", "class_teacher_id", "class_teacher_name", "description",
            "is_active", "promotes_to_class_id", "students_count",
            "created_at", "updated_at"})
    public record ClassResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("school_id") Long schoolId,
            @JsonProperty("name") String name,
            @JsonProperty("section") String section,
            @JsonProperty("display_name") String displayName,
            @JsonProperty("grade_level") int gradeLevel,
            @JsonProperty("capacity") int capacity,
            @JsonProperty("class_teacher_id") Long classTeacherId,
            @JsonProperty("class_teacher_name") String classTeacherName,
            @JsonProperty("description") String description,
            @JsonProperty("is_active") boolean active,
            @JsonProperty("promotes_to_class_id") Long promotesToClassId,
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @JsonProperty("students_count") Long studentsCount,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {}

    /** The trimmed shape returned by {@code getSimpleClasses()}. */
    @JsonPropertyOrder({"id", "name", "section", "display_name", "grade_level"})
    public record SimpleClassResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("name") String name,
            @JsonProperty("section") String section,
            @JsonProperty("display_name") String displayName,
            @JsonProperty("grade_level") int gradeLevel
    ) {}

    /** One enrolled student, with the pivot fields the UI needs. */
    @JsonPropertyOrder({"id", "student_id", "admission_number", "first_name", "last_name",
            "full_name", "roll_number", "enrolled_date", "left_date", "is_active",
            "enrollment_type"})
    public record EnrolledStudentResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("student_id") Long studentId,
            @JsonProperty("admission_number") String admissionNumber,
            @JsonProperty("first_name") String firstName,
            @JsonProperty("last_name") String lastName,
            @JsonProperty("full_name") String fullName,
            @JsonProperty("roll_number") int rollNumber,
            @JsonProperty("enrolled_date") LocalDate enrolledDate,
            @JsonProperty("left_date") LocalDate leftDate,
            @JsonProperty("is_active") boolean active,
            @JsonProperty("enrollment_type") String enrollmentType
    ) {}

    /** Fields accepted on create and update. */
    public record ClassInput(
            String name,
            String section,
            Integer gradeLevel,
            Integer capacity,
            Long classTeacherId,
            String description,
            Boolean active,
            Long promotesToClassId
    ) {}

    // -------------------------------------------------------------------------
    // Reads
    // -------------------------------------------------------------------------

    @Transactional(readOnly = true)
    public Page<ClassResponse> list(int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();
        Sort sort = Sort.by("gradeLevel").ascending().and(Sort.by("name").ascending());

        return classRepository.findBySchoolId(schoolId, PageRequest.of(page, perPage, sort))
                .map(this::toResponseWithCount);
    }

    /** Lightweight list for dropdowns. */
    @Transactional(readOnly = true)
    public List<SimpleClassResponse> simple() {
        Long schoolId = TenantContext.requireSchoolId();
        return classRepository.findBySchoolIdAndActiveTrueOrderByGradeLevelAscNameAsc(schoolId)
                .stream()
                .map(c -> new SimpleClassResponse(
                        c.getId(), c.getName(), c.getSection(),
                        c.getDisplayName(), c.getGradeLevel()))
                .toList();
    }

    @Transactional(readOnly = true)
    public ClassResponse get(Long id) {
        return toResponseWithCount(loadForSchool(id));
    }

    /** Classes where the given teacher is the form teacher. */
    @Transactional(readOnly = true)
    public List<ClassResponse> byTeacher(Long teacherId) {
        Long schoolId = TenantContext.requireSchoolId();
        return classRepository
                .findBySchoolIdAndClassTeacherIdOrderByGradeLevelAscNameAsc(schoolId, teacherId)
                .stream()
                .map(this::toResponseWithCount)
                .toList();
    }

    /** The calling teacher's own classes. */
    @Transactional(readOnly = true)
    public List<ClassResponse> myClasses(Long userId) {
        Teacher teacher = teacherRepository.findByUserId(userId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("Teacher profile not found"));
        return byTeacher(teacher.getId());
    }

    @Transactional(readOnly = true)
    public List<EnrolledStudentResponse> students(Long classId) {
        loadForSchool(classId);   // tenant guard
        return enrollmentRepository.findByClassRoomIdAndActiveTrueOrderByRollNumberAsc(classId)
                .stream()
                .map(ClassService::toEnrolledStudent)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<SubjectService.SubjectResponse> subjects(Long classId) {
        loadForSchool(classId);
        return subjectRepository.findByClassId(classId).stream()
                .map(s -> new SubjectService.SubjectResponse(
                        s.getId(), s.getSchool().getId(), s.getName(), s.getCode(),
                        s.getDescription(), s.isActive(), s.getCreatedAt(), s.getUpdatedAt()))
                .toList();
    }

    // -------------------------------------------------------------------------
    // Writes
    // -------------------------------------------------------------------------

    @Transactional
    public ClassResponse create(ClassInput input) {
        Long schoolId = TenantContext.requireSchoolId();
        School school = schoolRepository.findById(schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("School not found"));

        if (classRepository.existsByNameAndSection(schoolId, input.name(), input.section(), null)) {
            throw ApiExceptions.Validation.of("name",
                    "A class with this name and section already exists.");
        }

        ClassRoom classRoom = new ClassRoom();
        classRoom.setSchool(school);
        classRoom.setName(input.name());
        classRoom.setSection(input.section());
        classRoom.setGradeLevel(input.gradeLevel() != null ? input.gradeLevel() : 0);
        classRoom.setCapacity(input.capacity() != null ? input.capacity() : 30);
        classRoom.setClassTeacher(resolveTeacher(input.classTeacherId(), schoolId));
        classRoom.setDescription(input.description());
        classRoom.setActive(input.active() == null || input.active());
        classRoom.setPromotesToClass(resolveClass(input.promotesToClassId(), schoolId));

        return toResponseWithCount(classRepository.save(classRoom));
    }

    @Transactional
    public ClassResponse update(Long id, ClassInput input) {
        ClassRoom classRoom = loadForSchool(id);
        Long schoolId = classRoom.getSchool().getId();

        String newName = input.name() != null ? input.name() : classRoom.getName();
        String newSection = input.section() != null ? input.section() : classRoom.getSection();
        if (classRepository.existsByNameAndSection(schoolId, newName, newSection, id)) {
            throw ApiExceptions.Validation.of("name",
                    "A class with this name and section already exists.");
        }

        if (input.name() != null) {
            classRoom.setName(input.name());
        }
        if (input.section() != null) {
            classRoom.setSection(input.section());
        }
        if (input.gradeLevel() != null) {
            classRoom.setGradeLevel(input.gradeLevel());
        }
        if (input.capacity() != null) {
            classRoom.setCapacity(input.capacity());
        }
        if (input.classTeacherId() != null) {
            classRoom.setClassTeacher(resolveTeacher(input.classTeacherId(), schoolId));
        }
        if (input.description() != null) {
            classRoom.setDescription(input.description());
        }
        if (input.active() != null) {
            classRoom.setActive(input.active());
        }
        if (input.promotesToClassId() != null) {
            classRoom.setPromotesToClass(resolveClass(input.promotesToClassId(), schoolId));
        }

        return toResponseWithCount(classRepository.save(classRoom));
    }

    @Transactional
    public void delete(Long id) {
        classRepository.delete(loadForSchool(id));
    }

    /**
     * Enrols students into a class.
     *
     * <p><b>Additive</b> — the source uses {@code attach()}, not {@code sync()}, so
     * existing enrolments are untouched. Students already in the class are skipped;
     * if <em>all</em> of them are already enrolled the whole call is rejected,
     * matching the source's error.
     *
     * <p>Roll numbers are assigned sequentially from the next free number.
     */
    @Transactional
    public ClassResponse assignStudents(Long classId, List<Long> studentIds) {
        ClassRoom classRoom = loadForSchool(classId);
        Long schoolId = classRoom.getSchool().getId();

        // Every student must belong to the caller's school.
        List<Student> students = studentRepository.findAllById(studentIds).stream()
                .filter(s -> s.getSchool().getId().equals(schoolId))
                .toList();

        if (students.size() != new LinkedHashSet<>(studentIds).size()) {
            throw new ApiExceptions.BusinessRule("Some students do not belong to your school");
        }

        List<Student> toEnroll = students.stream()
                .filter(s -> !enrollmentRepository.existsByClassRoomIdAndStudentId(classId, s.getId()))
                .toList();

        if (toEnroll.isEmpty()) {
            throw new ApiExceptions.BusinessRule(
                    "All selected students are already assigned to this class");
        }

        int nextRoll = nextRollNumber(classId);
        for (Student student : toEnroll) {
            ClassStudent enrollment = new ClassStudent();
            enrollment.setClassRoom(classRoom);
            enrollment.setStudent(student);
            enrollment.setAcademicYear(null);   // set by the promotion flow, not here
            enrollment.setRollNumber(nextRoll++);
            enrollment.setEnrolledDate(LocalDate.now());
            enrollment.setActive(true);
            enrollment.setEnrollmentType(ClassStudent.EnrollmentType.NEW_ADMISSION);
            enrollmentRepository.save(enrollment);
        }

        return toResponseWithCount(classRoom);
    }

    /**
     * Replaces a class's subject list.
     *
     * <p><b>Destructive</b> — the source uses {@code sync()}, so subjects not in the
     * supplied list are <em>detached</em>. Note the asymmetry with
     * {@link #assignStudents}, which is additive; the two endpoints read alike but
     * behave differently.
     */
    @Transactional
    public List<SubjectService.SubjectResponse> assignSubjects(Long classId, List<Long> subjectIds) {
        ClassRoom classRoom = loadForSchool(classId);
        Long schoolId = classRoom.getSchool().getId();

        // Subjects must belong to the school AND be active.
        List<Subject> valid = subjectRepository.findAllById(subjectIds).stream()
                .filter(s -> s.getSchool().getId().equals(schoolId) && s.isActive())
                .toList();

        if (valid.size() != new LinkedHashSet<>(subjectIds).size()) {
            throw new ApiExceptions.BusinessRule(
                    "Some subjects do not belong to your school or are inactive");
        }

        classSubjectRepository.deleteByClassRoomId(classId);
        for (Subject subject : valid) {
            ClassSubject link = new ClassSubject();
            link.setClassRoom(classRoom);
            link.setSubject(subject);
            classSubjectRepository.save(link);
        }

        return subjects(classId);
    }

    /** Sets the default promotion target for a class. */
    @Transactional
    public ClassResponse setPromotionMapping(Long classId, Long promotesToClassId) {
        ClassRoom classRoom = loadForSchool(classId);

        if (promotesToClassId != null && promotesToClassId.equals(classId)) {
            throw ApiExceptions.Validation.of("promotes_to_class_id",
                    "A class cannot promote to itself.");
        }

        classRoom.setPromotesToClass(
                resolveClass(promotesToClassId, classRoom.getSchool().getId()));
        return toResponseWithCount(classRepository.save(classRoom));
    }

    // -------------------------------------------------------------------------

    /**
     * The next free roll number in a class.
     *
     * <p><b>Deviation (A19).</b> The source computes this as
     * {@code activeStudents()->max('roll_number') + 1} — over <em>active</em>
     * enrolments only. But the unique constraint {@code (class_id, roll_number)}
     * covers <em>all</em> rows, active or not. So if a departed student holds
     * roll 10 and the highest active is 9, the source hands out 10 and the insert
     * fails with a constraint violation.
     *
     * <p>The maximum is therefore taken across all enrolments, which is what the
     * constraint requires. Roll numbers are consequently never reused after a
     * student leaves — already true in the source, just now without the crash.
     */
    private int nextRollNumber(Long classId) {
        return enrollmentRepository.maxRollNumber(classId) + 1;
    }

    private ClassRoom loadForSchool(Long id) {
        Long schoolId = TenantContext.requireSchoolId();
        return classRepository.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("App\\Models\\ClassRoom", id));
    }

    private Teacher resolveTeacher(Long teacherId, Long schoolId) {
        if (teacherId == null) {
            return null;
        }
        Teacher teacher = teacherRepository.findById(teacherId)
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "class_teacher_id", "The selected class teacher id is invalid."));
        if (!teacher.getSchool().getId().equals(schoolId)) {
            throw ApiExceptions.Validation.of(
                    "class_teacher_id", "The selected class teacher id is invalid.");
        }
        return teacher;
    }

    private ClassRoom resolveClass(Long classId, Long schoolId) {
        if (classId == null) {
            return null;
        }
        return classRepository.findByIdAndSchoolId(classId, schoolId)
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "promotes_to_class_id", "The selected class is invalid."));
    }

    private ClassResponse toResponseWithCount(ClassRoom c) {
        return toResponse(c, classRepository.countActiveStudents(c.getId()));
    }

    private static ClassResponse toResponse(ClassRoom c, Long studentsCount) {
        Teacher teacher = c.getClassTeacher();
        return new ClassResponse(
                c.getId(),
                c.getSchool().getId(),
                c.getName(),
                c.getSection(),
                c.getDisplayName(),
                c.getGradeLevel(),
                c.getCapacity(),
                teacher == null ? null : teacher.getId(),
                teacher == null || teacher.getUser() == null ? null : teacher.getUser().getName(),
                c.getDescription(),
                c.isActive(),
                c.getPromotesToClass() == null ? null : c.getPromotesToClass().getId(),
                studentsCount,
                c.getCreatedAt(),
                c.getUpdatedAt());
    }

    private static EnrolledStudentResponse toEnrolledStudent(ClassStudent e) {
        Student s = e.getStudent();
        return new EnrolledStudentResponse(
                e.getId(),
                s.getId(),
                s.getAdmissionNumber(),
                s.getFirstName(),
                s.getLastName(),
                s.getFullName(),
                e.getRollNumber(),
                e.getEnrolledDate(),
                e.getLeftDate(),
                e.isActive(),
                e.getEnrollmentType() == null ? null : e.getEnrollmentType().getValue());
    }

    /** Distinct ids, preserving order — used to validate assignment payloads. */
    static Set<Long> distinct(List<Long> ids) {
        return new LinkedHashSet<>(ids == null ? new ArrayList<>() : ids);
    }
}
