package com.schoolsaavy.identity.repository;

import com.schoolsaavy.identity.domain.Student;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/** {@code students}. Full querying arrives with Module 3. */
public interface StudentRepository extends JpaRepository<Student, Long> {

    Optional<Student> findByAdmissionNumber(String admissionNumber);

    boolean existsByAdmissionNumber(String admissionNumber);

    List<Student> findBySchoolId(Long schoolId);
}
