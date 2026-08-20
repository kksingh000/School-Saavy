package com.schoolsaavy.academics.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.schoolsaavy.academics.domain.Subject;
import com.schoolsaavy.academics.repository.SubjectRepository;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.repository.SchoolRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * Subjects — the counterpart of {@code SubjectController}, which uses Laravel's
 * {@code apiResource} plus two extra lookups.
 */
@Service
public class SubjectService {

    private final SubjectRepository repository;
    private final SchoolRepository schoolRepository;

    public SubjectService(SubjectRepository repository, SchoolRepository schoolRepository) {
        this.repository = repository;
        this.schoolRepository = schoolRepository;
    }

    /** {@code SubjectResource}. */
    @JsonPropertyOrder({"id", "school_id", "name", "code", "description",
            "is_active", "created_at", "updated_at"})
    public record SubjectResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("school_id") Long schoolId,
            @JsonProperty("name") String name,
            @JsonProperty("code") String code,
            @JsonProperty("description") String description,
            @JsonProperty("is_active") boolean active,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {}

    /** Fields accepted on create and update. */
    public record SubjectInput(String name, String code, String description, Boolean active) {}

    @Transactional(readOnly = true)
    public Page<SubjectResponse> list(int page, int perPage) {
        Long schoolId = TenantContext.requireSchoolId();
        return repository.findBySchoolId(schoolId,
                        PageRequest.of(page, perPage, Sort.by("name").ascending()))
                .map(this::toResponse);
    }

    @Transactional(readOnly = true)
    public SubjectResponse get(Long id) {
        return toResponse(loadForSchool(id));
    }

    @Transactional(readOnly = true)
    public List<SubjectResponse> byClass(Long classId) {
        return repository.findByClassId(classId).stream().map(this::toResponse).toList();
    }

    /**
     * Subjects a teacher is timetabled for.
     *
     * <p>There is no teacher-subject link table, so this is derived from
     * {@code class_schedules} — "subjects they have periods for".
     */
    @Transactional(readOnly = true)
    public List<SubjectResponse> byTeacher(Long teacherId) {
        return repository.findByTeacherId(teacherId).stream().map(this::toResponse).toList();
    }

    @Transactional
    public SubjectResponse create(SubjectInput input) {
        Long schoolId = TenantContext.requireSchoolId();
        School school = schoolRepository.findById(schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("School not found"));

        // `code` is globally unique in this schema, so the clash may be with
        // another tenant's subject entirely.
        if (repository.existsByCode(input.code(), null)) {
            throw ApiExceptions.Validation.of("code", "The code has already been taken.");
        }

        Subject subject = new Subject();
        subject.setSchool(school);
        subject.setName(input.name());
        subject.setCode(input.code());
        subject.setDescription(input.description());
        subject.setActive(input.active() == null || input.active());

        return toResponse(repository.save(subject));
    }

    @Transactional
    public SubjectResponse update(Long id, SubjectInput input) {
        Subject subject = loadForSchool(id);

        if (input.code() != null && !input.code().equals(subject.getCode())) {
            if (repository.existsByCode(input.code(), id)) {
                throw ApiExceptions.Validation.of("code", "The code has already been taken.");
            }
            subject.setCode(input.code());
        }
        if (input.name() != null) {
            subject.setName(input.name());
        }
        if (input.description() != null) {
            subject.setDescription(input.description());
        }
        if (input.active() != null) {
            subject.setActive(input.active());
        }

        return toResponse(repository.save(subject));
    }

    /** Soft-delete; the {@code class_subject} links cascade at the database. */
    @Transactional
    public void delete(Long id) {
        repository.delete(loadForSchool(id));
    }

    private Subject loadForSchool(Long id) {
        Long schoolId = TenantContext.requireSchoolId();
        return repository.findByIdAndSchoolId(id, schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("App\\Models\\Subject", id));
    }

    private SubjectResponse toResponse(Subject s) {
        return new SubjectResponse(
                s.getId(), s.getSchool().getId(), s.getName(), s.getCode(),
                s.getDescription(), s.isActive(), s.getCreatedAt(), s.getUpdatedAt());
    }
}
