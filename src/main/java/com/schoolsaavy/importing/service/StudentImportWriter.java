package com.schoolsaavy.importing.service;

import com.schoolsaavy.academics.domain.ClassRoom;
import com.schoolsaavy.academics.domain.ClassStudent;
import com.schoolsaavy.academics.repository.ClassRoomRepository;
import com.schoolsaavy.academics.repository.ClassStudentRepository;
import com.schoolsaavy.academics.service.RollNumberService;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.identity.domain.Gender;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.domain.Student;
import com.schoolsaavy.identity.repository.SchoolRepository;
import com.schoolsaavy.identity.repository.StudentRepository;
import com.schoolsaavy.identity.repository.UserRepository;
import com.schoolsaavy.importing.domain.StudentImport;
import com.schoolsaavy.importing.domain.StudentImportError;
import com.schoolsaavy.importing.repository.StudentImportErrorRepository;
import com.schoolsaavy.importing.repository.StudentImportRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

/**
 * The transactional units of a student import.
 *
 * <p>A separate bean from {@link StudentImportService} because Spring applies
 * {@code @Transactional} through a proxy: a method calling another method on
 * <em>itself</em> bypasses the proxy entirely and the annotation does nothing.
 * This is the fourth place in this migration where that would have bitten.
 *
 * <p>Each row commits on its own, which is what lets a file of five hundred
 * students import 499 and report the one with a duplicate admission number,
 * rather than rolling back the lot.
 */
@Service
public class StudentImportWriter {

    private static final Logger log = LoggerFactory.getLogger(StudentImportWriter.class);

    /**
     * Stored in {@code file_path} when the upload is not kept.
     *
     * <p>The column is {@code NOT NULL}, and a path to a file that was never
     * written would be worse than saying so plainly.
     */
    static final String NOT_RETAINED = "(not retained)";

    private final StudentImportRepository imports;
    private final StudentImportErrorRepository errors;
    private final StudentRepository students;
    private final ClassRoomRepository classes;
    private final ClassStudentRepository enrolments;
    private final RollNumberService rollNumbers;
    private final SchoolRepository schools;
    private final UserRepository users;
    private final ParentLinker parentLinker;

    public StudentImportWriter(StudentImportRepository imports,
                               StudentImportErrorRepository errors,
                               StudentRepository students,
                               ClassRoomRepository classes,
                               ClassStudentRepository enrolments,
                               RollNumberService rollNumbers,
                               SchoolRepository schools,
                               UserRepository users,
                               ParentLinker parentLinker) {
        this.imports = imports;
        this.errors = errors;
        this.students = students;
        this.classes = classes;
        this.enrolments = enrolments;
        this.rollNumbers = rollNumbers;
        this.schools = schools;
        this.users = users;
        this.parentLinker = parentLinker;
    }

    @Transactional
    public StudentImport create(String fileName, long fileSize, String storageKey, Long userId) {
        Long schoolId = TenantContext.requireSchoolId();

        StudentImport record = new StudentImport();
        record.setSchool(schools.getReferenceById(schoolId));
        record.setUser(users.getReferenceById(userId));
        record.setFileName(fileName);
        // NOT NULL in the schema. The uploaded file is deliberately not retained
        // (it holds children's names and dates of birth, and the rejected rows are
        // already kept individually), so a sentinel records that rather than a
        // path to something that was never written.
        record.setFilePath(storageKey == null ? NOT_RETAINED : storageKey);
        record.setFileSize(fileSize);

        return imports.save(record);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markProcessing(Long importId, int totalRows) {
        imports.findById(importId).ifPresent(record -> {
            record.markProcessing(totalRows);
            imports.save(record);
        });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordSuccess(Long importId) {
        imports.findById(importId).ifPresent(record -> {
            record.recordRow(true);
            imports.save(record);
        });
    }

    /**
     * Records a rejected row, keeping its cells verbatim.
     *
     * <p>{@code REQUIRES_NEW} so the error survives even when the attempt that
     * produced it left its own transaction marked rollback-only.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordFailure(Long importId, int rowNumber,
                              Map<String, String> rowData, List<String> reasons) {
        imports.findById(importId).ifPresent(record -> {
            record.recordRow(false);
            imports.save(record);
            errors.save(new StudentImportError(record, rowNumber,
                    StudentImportRow.asRowData(rowData), List.copyOf(reasons)));
        });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void complete(Long importId) {
        imports.findById(importId).ifPresent(record -> {
            record.markCompleted();
            imports.save(record);
        });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void fail(Long importId, Map<String, Object> summary) {
        imports.findById(importId).ifPresent(record -> {
            record.markFailed(summary);
            imports.save(record);
        });
    }

    /**
     * Writes one student, and their class placement if the row asked for one.
     *
     * <p>{@code REQUIRES_NEW} so a failure here — a duplicate admission number, an
     * unknown class — rolls back only this student.
     *
     * <p>Parents named on the row are linked too — see {@link ParentLinker}. No
     * credential is generated, transmitted or logged: a new parent account gets a
     * random discarded password and the parent signs in through the existing
     * password-reset flow (D-067).
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void persistStudent(Long importId, StudentImportRow row) {
        Long schoolId = TenantContext.requireSchoolId();

        // The admission-number unique key is global, not per school (A21), so a
        // clash may be with another school's student entirely. Checked here to give
        // a comprehensible message rather than a constraint-violation stack trace.
        if (students.existsByAdmissionNumber(row.admissionNumber())) {
            throw new ApiExceptions.BusinessRule(
                    "A student with admission number " + row.admissionNumber() + " already exists");
        }

        School school = schools.getReferenceById(schoolId);

        Student student = new Student();
        student.setSchool(school);
        student.setAdmissionNumber(row.admissionNumber());
        student.setFirstName(row.firstName());
        student.setLastName(row.lastName());
        student.setDateOfBirth(row.dateOfBirth());
        student.setGender(Gender.fromValue(row.gender()));
        student.setAdmissionDate(row.admissionDate() == null ? LocalDate.now() : row.admissionDate());
        student.setBloodGroup(row.bloodGroup());
        student.setAddress(row.address());
        student.setPhone(row.phone());

        Student saved = students.save(student);

        if (row.hasClassPlacement()) {
            enrol(saved, row);
        }

        // Inside the same transaction as the student: a student imported without
        // the parents the file named is a half-done job, and rolling both back
        // leaves the row reportable and re-runnable.
        parentLinker.link(saved, row);
    }

    /**
     * Places the student in the named class.
     *
     * <p>The class is matched on name and section within the school. An unknown
     * class is an error for the row rather than a silently unplaced student — the
     * whole point of naming it was to place them.
     */
    private void enrol(Student student, StudentImportRow row) {
        Long schoolId = student.getSchool().getId();

        ClassRoom classRoom = classes
                .findBySchoolIdAndNameAndSection(schoolId, row.className(), row.classSection())
                .orElseThrow(() -> new ApiExceptions.BusinessRule(
                        "No class named " + row.className()
                                + (row.classSection() == null ? "" : " " + row.classSection())
                                + " exists in this school"));

        int rollNumber = row.rollNumber() != null
                ? row.rollNumber()
                : rollNumbers.next(classRoom.getId());

        if (row.rollNumber() != null
                && enrolments.existsByClassRoomIdAndRollNumber(classRoom.getId(), rollNumber)) {
            // The unique key covers inactive rows too, so a departed student's
            // number is still taken (A19).
            throw new ApiExceptions.BusinessRule(
                    "Roll number " + rollNumber + " is already used in " + row.className());
        }

        ClassStudent enrolment = new ClassStudent();
        enrolment.setClassRoom(classRoom);
        enrolment.setStudent(student);
        enrolment.setRollNumber(rollNumber);
        enrolment.setEnrolledDate(LocalDate.now());
        enrolment.setActive(true);
        enrolment.setEnrollmentType(ClassStudent.EnrollmentType.NEW_ADMISSION);
        enrolment.setEnrollmentNotes("Created by bulk import");

        enrolments.save(enrolment);
    }
}
