package com.schoolsaavy.fees.repository;

import com.schoolsaavy.fees.domain.Payment;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Optional;

/** {@code payments} — the live payment table. */
public interface PaymentRepository extends JpaRepository<Payment, Long> {

    @EntityGraph(attributePaths = {"student"})
    Page<Payment> findBySchoolIdOrderByDateDesc(Long schoolId, Pageable pageable);

    @EntityGraph(attributePaths = {"student"})
    Page<Payment> findBySchoolIdAndStudentIdOrderByDateDesc(Long schoolId, Long studentId,
                                                            Pageable pageable);

    Optional<Payment> findByIdAndSchoolId(Long id, Long schoolId);

    /** Collections over a window, for the dashboard's fee analytics. */
    @Query("""
           select coalesce(sum(p.amount), 0) from Payment p
           where p.school.id = :schoolId
             and p.status = com.schoolsaavy.fees.domain.PaymentStatus.SUCCESS
             and p.date between :from and :to
           """)
    BigDecimal totalCollected(@Param("schoolId") Long schoolId,
                              @Param("from") LocalDateTime from,
                              @Param("to") LocalDateTime to);
}
