package com.schoolsaavy.academics.repository;

import com.schoolsaavy.academics.domain.ClassSubject;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

/** {@code class_subject} — which subjects a class is taught. */
public interface ClassSubjectRepository extends JpaRepository<ClassSubject, Long> {

    List<ClassSubject> findByClassRoomId(Long classId);

    boolean existsByClassRoomIdAndSubjectId(Long classId, Long subjectId);

    @Modifying
    @Query("delete from ClassSubject cs where cs.classRoom.id = :classId")
    int deleteByClassRoomId(@Param("classId") Long classId);

    @Modifying
    @Query("delete from ClassSubject cs where cs.classRoom.id = :classId and cs.subject.id = :subjectId")
    int deleteByClassRoomIdAndSubjectId(@Param("classId") Long classId,
                                        @Param("subjectId") Long subjectId);
}
