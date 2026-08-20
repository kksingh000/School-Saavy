package com.schoolsaavy.academics.service;

import com.schoolsaavy.academics.repository.ClassRoomRepository;
import com.schoolsaavy.academics.repository.ClassStudentRepository;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Roll-number allocation within a class.
 *
 * <p>Roll numbers live on {@code class_student}, not on the student — migration
 * {@code 2025_08_20_175619} dropped {@code students.roll_number} because the
 * number is per-enrolment.
 *
 * <p><b>All queries here consider inactive enrolments too.</b> The unique key
 * {@code (class_id, roll_number)} has no {@code is_active} predicate, so a
 * departed student's number remains reserved. Computing availability from active
 * rows alone — as the source does — hands out numbers that then fail to insert
 * (A19 / D-028).
 */
@Service
public class RollNumberService {

    private final ClassRoomRepository classRepository;
    private final ClassStudentRepository enrollmentRepository;

    public RollNumberService(ClassRoomRepository classRepository,
                             ClassStudentRepository enrollmentRepository) {
        this.classRepository = classRepository;
        this.enrollmentRepository = enrollmentRepository;
    }

    /** The next free number: highest issued + 1. */
    @Transactional(readOnly = true)
    public int next(Long classId) {
        requireActiveClass(classId);
        return enrollmentRepository.maxRollNumber(classId) + 1;
    }

    /**
     * Free numbers in {@code 1..limit}, i.e. the gaps left by departed students
     * plus everything above the current maximum.
     */
    @Transactional(readOnly = true)
    public List<Integer> available(Long classId, int limit) {
        requireActiveClass(classId);
        Set<Integer> used = new TreeSet<>(enrollmentRepository.findUsedRollNumbers(classId));

        List<Integer> free = new ArrayList<>();
        for (int n = 1; n <= limit && free.size() < limit; n++) {
            if (!used.contains(n)) {
                free.add(n);
            }
        }
        return free;
    }

    @Transactional(readOnly = true)
    public boolean isAvailable(Long classId, int rollNumber) {
        requireActiveClass(classId);
        return !enrollmentRepository.existsByClassRoomIdAndRollNumber(classId, rollNumber);
    }

    /** Allocation statistics for a class. */
    @Transactional(readOnly = true)
    public Map<String, Object> statistics(Long classId) {
        var classRoom = requireActiveClass(classId);

        List<Integer> used = enrollmentRepository.findUsedRollNumbers(classId);
        long active = classRepository.countActiveStudents(classId);
        int highest = used.stream().mapToInt(Integer::intValue).max().orElse(0);

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("class_id", classId);
        stats.put("class_name", classRoom.getDisplayName());
        stats.put("capacity", classRoom.getCapacity());
        stats.put("active_students", active);
        stats.put("assigned_numbers", used.size());
        // Reserved-but-unused: numbers held by enrolments that are no longer active.
        stats.put("reserved_by_former_students", used.size() - active);
        stats.put("highest_assigned", highest);
        stats.put("next_available", highest + 1);
        return stats;
    }

    /** A contiguous block of free numbers, for bulk enrolment. */
    @Transactional(readOnly = true)
    public List<Integer> generateBulk(Long classId, int count) {
        if (count < 1) {
            throw ApiExceptions.Validation.of("count", "The count field must be at least 1.");
        }
        requireActiveClass(classId);

        int start = enrollmentRepository.maxRollNumber(classId) + 1;
        List<Integer> numbers = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            numbers.add(start + i);
        }
        return numbers;
    }

    /**
     * Loads the class, enforcing the tenant boundary and the active check the
     * source applies ({@code where('is_active', true)}).
     */
    private com.schoolsaavy.academics.domain.ClassRoom requireActiveClass(Long classId) {
        Long schoolId = TenantContext.requireSchoolId();
        var classRoom = classRepository.findByIdAndSchoolId(classId, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("Class not found or inactive"));

        if (!classRoom.isActive()) {
            throw new ApiExceptions.ResourceNotFound("Class not found or inactive");
        }
        return classRoom;
    }
}
