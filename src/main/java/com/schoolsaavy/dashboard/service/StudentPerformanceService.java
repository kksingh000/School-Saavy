package com.schoolsaavy.dashboard.service;

import com.schoolsaavy.academics.repository.ClassRoomRepository;
import com.schoolsaavy.academics.repository.ClassStudentRepository;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.dashboard.repository.PerformanceQuery;
import com.schoolsaavy.identity.domain.Student;
import com.schoolsaavy.identity.repository.StudentRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One student's performance, and how it compares to their class.
 *
 * <p>Ports {@code StudentPerformanceController}.
 *
 * <h2>A58 — the source's performance endpoints are not tenant-scoped</h2>
 * {@code getPerformanceReport()} and {@code getClassPerformanceComparison()} both
 * open with {@code Student::findOrFail($studentId)} — no school filter. Any
 * authenticated administrator can pull the attendance, assignment and assessment
 * record of a child at <em>any other school</em> by guessing an id, and ids are
 * sequential.
 *
 * <p>{@code getClassPerformanceAnalytics()} has the same shape on {@code classId}.
 *
 * <p>Every lookup here is scoped by {@code TenantContext}. This is a plain
 * cross-tenant read of children's records; it is not preserved.
 */
@Service
public class StudentPerformanceService {

    private final PerformanceQuery performance;
    private final StudentRepository students;
    private final ClassRoomRepository classes;
    private final ClassStudentRepository enrolments;

    public StudentPerformanceService(PerformanceQuery performance,
                                     StudentRepository students,
                                     ClassRoomRepository classes,
                                     ClassStudentRepository enrolments) {
        this.performance = performance;
        this.students = students;
        this.classes = classes;
        this.enrolments = enrolments;
    }

    /**
     * A student's month: attendance, assignments, assessments.
     *
     * <p>The month is a whole calendar month, so the figures line up with what a
     * parent sees on a monthly report card.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> report(Long studentId, int month, int year) {
        Long schoolId = TenantContext.requireSchoolId();
        Student student = requireStudent(studentId, schoolId);

        YearMonth period = YearMonth.of(year, month);
        LocalDate from = period.atDay(1);
        LocalDate to = period.atEndOfMonth();

        var attendance = performance.attendanceFor(studentId, from, to);
        var assignments = performance.assignmentsFor(studentId, from, to);
        BigDecimal assessmentAverage = performance.assessmentAverageFor(studentId, from, to);

        long present = orZero(attendance.getPresent());
        long absent = orZero(attendance.getAbsent());
        long recorded = present + absent;

        Map<String, Object> attendanceBlock = new LinkedHashMap<>();
        attendanceBlock.put("present", present);
        attendanceBlock.put("absent", absent);
        attendanceBlock.put("days_recorded", recorded);
        attendanceBlock.put("percentage", percentage(present, recorded));

        long assigned = orZero(assignments.getAssigned());
        long submitted = orZero(assignments.getSubmitted());

        Map<String, Object> assignmentBlock = new LinkedHashMap<>();
        assignmentBlock.put("assigned", assigned);
        assignmentBlock.put("submitted", submitted);
        assignmentBlock.put("graded", orZero(assignments.getGraded()));
        assignmentBlock.put("submission_rate", percentage(submitted, assigned));
        assignmentBlock.put("average_percentage", orZero(assignments.getAveragePercentage()));

        Map<String, Object> assessmentBlock = new LinkedHashMap<>();
        assessmentBlock.put("average_percentage", orZero(assessmentAverage));

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("student", studentRef(student));
        payload.put("period", periodRef(period));
        payload.put("attendance", attendanceBlock);
        payload.put("assignments", assignmentBlock);
        payload.put("assessments", assessmentBlock);
        return payload;
    }

    /**
     * How a student compares to their classmates.
     *
     * <p>Reports the student's figures, the class mean, and their rank — but
     * <b>not</b> other students' names or individual scores. A comparison is
     * legitimate; handing one parent a ranked list of every child in the class is
     * not, and the source's own response shape does not need it.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> classComparison(Long studentId, int month, int year) {
        Long schoolId = TenantContext.requireSchoolId();
        Student student = requireStudent(studentId, schoolId);

        var enrolment = enrolments.findCurrentEnrollment(studentId)
                .orElseThrow(() -> new ApiExceptions.BusinessRule(
                        "Student is not assigned to any class"));

        Long classId = enrolment.getClassRoom().getId();
        YearMonth period = YearMonth.of(year, month);
        LocalDate from = period.atDay(1);
        LocalDate to = period.atEndOfMonth();

        BigDecimal studentAverage = orZero(
                performance.assessmentAverageFor(studentId, from, to));

        List<BigDecimal> classAverages = performance
                .assessmentAveragesForClass(classId, from, to).stream()
                .map(StudentPerformanceService::orZero)
                .toList();

        BigDecimal classMean = mean(classAverages);

        // Rank counts how many scored strictly higher, so equal scores share a
        // rank rather than being ordered arbitrarily.
        long higher = classAverages.stream()
                .filter(other -> other.compareTo(studentAverage) > 0)
                .count();

        Map<String, Object> comparison = new LinkedHashMap<>();
        comparison.put("student_average", studentAverage);
        comparison.put("class_average", classMean);
        comparison.put("difference", studentAverage.subtract(classMean));
        comparison.put("rank", higher + 1);
        comparison.put("class_size", classAverages.size());
        comparison.put("above_class_average", studentAverage.compareTo(classMean) > 0);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("student", studentRef(student));
        payload.put("class", Map.of(
                "id", classId,
                "name", enrolment.getClassRoom().getName()));
        payload.put("period", periodRef(period));
        payload.put("comparison", comparison);
        return payload;
    }

    /**
     * A whole class's performance over a period.
     *
     * <p>Admin-facing, so this one does carry per-student figures — an
     * administrator reviewing a class needs to see who is struggling. It is scoped
     * to their own school, which the source does not check.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> classAnalytics(Long classId, int month, int year) {
        Long schoolId = TenantContext.requireSchoolId();

        var classRoom = classes.findByIdAndSchoolId(classId, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\ClassRoom", classId));

        YearMonth period = YearMonth.of(year, month);
        LocalDate from = period.atDay(1);
        LocalDate to = period.atEndOfMonth();

        List<Map<String, Object>> students = new ArrayList<>();
        List<BigDecimal> averages = new ArrayList<>();

        for (var row : performance.classPerformance(classId, from, to)) {
            BigDecimal average = orZero(row.getAssessmentAverage());
            averages.add(average);

            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("student_id", row.getStudentId());
            entry.put("student_name", row.getStudentName());
            entry.put("attendance_percentage", orZero(row.getAttendancePercentage()));
            entry.put("assessment_average", average);
            students.add(entry);
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("student_count", students.size());
        summary.put("class_average", mean(averages));
        summary.put("highest", averages.stream().max(BigDecimal::compareTo).orElse(BigDecimal.ZERO));
        summary.put("lowest", averages.stream().min(BigDecimal::compareTo).orElse(BigDecimal.ZERO));

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("class", Map.of("id", classId, "name", classRoom.getName()));
        payload.put("period", periodRef(period));
        payload.put("summary", summary);
        payload.put("students", students);
        return payload;
    }

    // --- helpers -------------------------------------------------------------

    /**
     * Loads a student, refusing one from another school.
     *
     * <p>A 404 rather than a 403: confirming that a student id exists elsewhere
     * would itself leak, and the caller has no legitimate reason to distinguish
     * "not yours" from "not found".
     */
    private Student requireStudent(Long studentId, Long schoolId) {
        return students.findById(studentId)
                .filter(s -> s.getSchool().getId().equals(schoolId) && !s.isDeleted())
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound(
                        "App\\Models\\Student", studentId));
    }

    private static Map<String, Object> studentRef(Student student) {
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("id", student.getId());
        ref.put("name", student.getFullName());
        ref.put("admission_number", student.getAdmissionNumber());
        return ref;
    }

    private static Map<String, Object> periodRef(YearMonth period) {
        Map<String, Object> ref = new LinkedHashMap<>();
        ref.put("month", period.getMonthValue());
        ref.put("year", period.getYear());
        ref.put("from", period.atDay(1));
        ref.put("to", period.atEndOfMonth());
        return ref;
    }

    private static double percentage(long part, long whole) {
        if (whole == 0) {
            return 0.0;
        }
        return Math.round((part * 10000.0) / whole) / 100.0;
    }

    private static BigDecimal mean(List<BigDecimal> values) {
        if (values.isEmpty()) {
            return BigDecimal.ZERO;
        }
        return values.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(new BigDecimal(values.size()), 2, RoundingMode.HALF_UP);
    }

    private static long orZero(Long value) {
        return value == null ? 0L : value;
    }

    private static BigDecimal orZero(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
