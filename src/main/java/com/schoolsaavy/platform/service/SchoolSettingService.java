package com.schoolsaavy.platform.service;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.identity.domain.School;
import com.schoolsaavy.identity.repository.SchoolRepository;
import com.schoolsaavy.platform.domain.SchoolSetting;
import com.schoolsaavy.platform.repository.SchoolSettingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Per-school key/value settings — the counterpart of
 * {@code SchoolSettingController} plus the static helpers on the
 * {@code SchoolSetting} model.
 *
 * <p>Values are stored as text and interpreted through {@link SettingValueCodec},
 * which reproduces PHP's cast rules exactly (including {@code (bool) "false"}
 * being true).
 */
@Service
public class SchoolSettingService {

    private final SchoolSettingRepository repository;
    private final SchoolRepository schoolRepository;
    private final SettingValueCodec codec;

    public SchoolSettingService(SchoolSettingRepository repository,
                                SchoolRepository schoolRepository,
                                SettingValueCodec codec) {
        this.repository = repository;
        this.schoolRepository = schoolRepository;
        this.codec = codec;
    }

    /**
     * A setting as the API presents it — the decoded {@code value}, not the raw
     * text.
     */
    @JsonInclude(JsonInclude.Include.ALWAYS)
    @JsonPropertyOrder({"id", "school_id", "key", "value", "type", "category",
            "description", "is_active", "created_at", "updated_at"})
    public record SettingResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("school_id") Long schoolId,
            @JsonProperty("key") String key,
            @JsonProperty("value") Object value,
            @JsonProperty("type") String type,
            @JsonProperty("category") String category,
            @JsonProperty("description") String description,
            @JsonProperty("is_active") boolean active,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {}

    @Transactional(readOnly = true)
    public List<SettingResponse> listAll() {
        Long schoolId = TenantContext.requireSchoolId();
        return repository.findAllForSchool(schoolId).stream().map(this::toResponse).toList();
    }

    /**
     * One setting by key.
     *
     * <p>Reads the row regardless of {@code is_active}, matching the controller —
     * unlike {@link #value(String, Object)}, which mirrors the model helper and
     * does filter on it. That asymmetry is in the source and is preserved.
     */
    @Transactional(readOnly = true)
    public SettingResponse get(String key) {
        Long schoolId = TenantContext.requireSchoolId();
        return repository.findBySchoolIdAndKey(schoolId, key)
                .map(this::toResponse)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("Setting not found"));
    }

    @Transactional(readOnly = true)
    public List<SettingResponse> byCategory(String category) {
        Long schoolId = TenantContext.requireSchoolId();
        return repository.findActiveByCategory(schoolId, category).stream()
                .map(this::toResponse)
                .toList();
    }

    /**
     * The decoded value of an <em>active</em> setting, or {@code defaultValue}.
     *
     * <p>Equivalent to {@code SchoolSetting::getSetting()}, which other services
     * use to read configuration such as the admission-number prefix.
     */
    @Transactional(readOnly = true)
    public Object value(String key, Object defaultValue) {
        Long schoolId = TenantContext.requireSchoolId();
        return repository.findActiveBySchoolIdAndKey(schoolId, key)
                .map(s -> codec.decode(s.getValue(), s.getType()))
                .orElse(defaultValue);
    }

    /**
     * Creates or replaces a setting — {@code SchoolSetting::setSetting()}, an
     * {@code updateOrCreate} keyed on {@code (school_id, key)}.
     *
     * <p>Note that it always resets {@code is_active} to true, so writing a value
     * silently re-enables a previously deactivated setting.
     */
    @Transactional
    public SettingResponse put(String key, Object value, String type,
                               String category, String description) {
        Long schoolId = TenantContext.requireSchoolId();
        School school = schoolRepository.findById(schoolId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("School not found"));

        String resolvedType = type != null ? type : SchoolSetting.TYPE_STRING;

        SchoolSetting setting = repository.findBySchoolIdAndKey(schoolId, key)
                .orElseGet(() -> new SchoolSetting(school, key, null, resolvedType, category, description));

        setting.setType(resolvedType);
        setting.setValue(codec.encode(value, resolvedType));
        if (category != null) {
            setting.setCategory(category);
        }
        setting.setDescription(description);
        setting.setActive(true);        // updateOrCreate always writes is_active => true

        return toResponse(repository.save(setting));
    }

    /** Bulk upsert, applying {@link #put} to each entry in order. */
    @Transactional
    public List<SettingResponse> putAll(List<BulkSettingEntry> entries) {
        return entries.stream()
                .map(e -> put(e.key(), e.value(), e.type(), e.category(), e.description()))
                .toList();
    }

    @Transactional
    public void delete(String key) {
        Long schoolId = TenantContext.requireSchoolId();
        if (repository.deleteBySchoolIdAndKey(schoolId, key) == 0) {
            throw new ApiExceptions.ResourceNotFound("Setting not found");
        }
    }

    /** A {@code key => decoded value} map, as {@code getSettingsByCategory()} returns. */
    @Transactional(readOnly = true)
    public Map<String, Object> categoryMap(String category) {
        Long schoolId = TenantContext.requireSchoolId();
        Map<String, Object> out = new LinkedHashMap<>();
        for (SchoolSetting s : repository.findActiveByCategory(schoolId, category)) {
            out.put(s.getKey(), codec.decode(s.getValue(), s.getType()));
        }
        return out;
    }

    private SettingResponse toResponse(SchoolSetting setting) {
        return new SettingResponse(
                setting.getId(),
                setting.getSchool().getId(),
                setting.getKey(),
                codec.decode(setting.getValue(), setting.getType()),
                setting.getType(),
                setting.getCategory(),
                setting.getDescription(),
                setting.isActive(),
                setting.getCreatedAt(),
                setting.getUpdatedAt());
    }

    /** One entry of a bulk update. */
    public record BulkSettingEntry(
            String key,
            Object value,
            String type,
            String category,
            String description
    ) {}
}
