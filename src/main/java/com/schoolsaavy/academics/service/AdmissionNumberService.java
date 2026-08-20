package com.schoolsaavy.academics.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.tenancy.TenantContext;
import com.schoolsaavy.identity.repository.StudentRepository;
import com.schoolsaavy.platform.domain.SchoolSetting;
import com.schoolsaavy.platform.service.SchoolSettingService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Admission-number generation — the counterpart of the private helpers on
 * {@code StudentService} that {@code AdmissionNumberController} drives.
 *
 * <h2>Format</h2>
 * A number is {@code [prefix][year][zero-padded sequence]}, each part driven by a
 * {@code school_settings} key:
 *
 * <table border="1">
 *   <caption>Settings consulted</caption>
 *   <tr><th>Key</th><th>Default</th><th>Effect</th></tr>
 *   <tr><td>{@code admission_number_prefix}</td><td>{@code ""}</td><td>Leading literal</td></tr>
 *   <tr><td>{@code admission_number_format}</td><td>{@code sequential}</td><td>{@code sequential} or {@code year_sequential}</td></tr>
 *   <tr><td>{@code admission_number_start_from}</td><td>{@code 1}</td><td>Sequence floor</td></tr>
 *   <tr><td>{@code admission_number_include_year}</td><td>{@code false}</td><td>Insert the year</td></tr>
 *   <tr><td>{@code admission_number_year_format}</td><td>{@code YYYY}</td><td>{@code YYYY} or {@code YY}</td></tr>
 *   <tr><td>{@code admission_number_padding}</td><td>{@code 4}</td><td>Zero-pad width</td></tr>
 * </table>
 *
 * <h2>How the next sequence is found</h2>
 * There is <strong>no counter column</strong>. The service loads every existing
 * admission number for the school, strips the prefix and year off each, takes the
 * numeric remainder, and adds one to the maximum. That is O(students) per
 * generation and inherently racy — two concurrent calls derive the same number and
 * one insert loses to the unique constraint. The retry loop below (up to 1000
 * attempts) is the source's mitigation, and is preserved.
 *
 * <p>A sequence table would fix both problems, but it is a schema change and would
 * alter the numbers issued, so it is left alone and flagged.
 */
@Service
public class AdmissionNumberService {

    static final String SETTING_PREFIX = "admission_number_prefix";
    static final String SETTING_FORMAT = "admission_number_format";
    static final String SETTING_START_FROM = "admission_number_start_from";
    static final String SETTING_INCLUDE_YEAR = "admission_number_include_year";
    static final String SETTING_YEAR_FORMAT = "admission_number_year_format";
    static final String SETTING_PADDING = "admission_number_padding";

    static final String FORMAT_YEAR_SEQUENTIAL = "year_sequential";
    static final String FORMAT_SEQUENTIAL = "sequential";

    /** {@code $maxAttempts = 1000} in the source. */
    private static final int MAX_ATTEMPTS = 1000;

    private final StudentRepository studentRepository;
    private final SchoolSettingService settingService;

    public AdmissionNumberService(StudentRepository studentRepository,
                                  SchoolSettingService settingService) {
        this.studentRepository = studentRepository;
        this.settingService = settingService;
    }

    /** The resolved settings for one school. */
    record Settings(String prefix, String format, int startFrom,
                    boolean includeYear, String yearFormat, int padding) {

        /** The year segment, or empty when {@code includeYear} is off. */
        String yearSegment(LocalDate today) {
            if (!includeYear) {
                return "";
            }
            return "YY".equalsIgnoreCase(yearFormat)
                    ? String.valueOf(today.getYear()).substring(2)
                    : String.valueOf(today.getYear());
        }
    }

    @JsonPropertyOrder({"prefix", "format", "start_from", "include_year",
            "year_format", "padding", "preview"})
    public record SettingsResponse(
            @JsonProperty("prefix") String prefix,
            @JsonProperty("format") String format,
            @JsonProperty("start_from") int startFrom,
            @JsonProperty("include_year") boolean includeYear,
            @JsonProperty("year_format") String yearFormat,
            @JsonProperty("padding") int padding,
            @JsonProperty("preview") String preview
    ) {}

    /** Generates one number, without persisting it. */
    @Transactional(readOnly = true)
    public String generate() {
        Long schoolId = TenantContext.requireSchoolId();
        return generateFor(schoolId, existingNumbers(schoolId), LocalDate.now());
    }

    /**
     * Generates several numbers in one pass.
     *
     * <p>Each generated value is added to the in-memory taken-set so a batch cannot
     * collide with itself — the source re-queries per number instead, which is both
     * slower and still racy across requests.
     */
    @Transactional(readOnly = true)
    public List<String> generateBatch(int count) {
        if (count < 1) {
            throw ApiExceptions.Validation.of("count", "The count field must be at least 1.");
        }

        Long schoolId = TenantContext.requireSchoolId();
        List<String> taken = new ArrayList<>(existingNumbers(schoolId));
        LocalDate today = LocalDate.now();

        List<String> generated = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            String number = generateFor(schoolId, taken, today);
            generated.add(number);
            taken.add(number);
        }
        return generated;
    }

    /** Whether a number is free within the school. */
    @Transactional(readOnly = true)
    public boolean isAvailable(String admissionNumber) {
        // admission_number carries a GLOBAL unique constraint, not per-school, so
        // a number taken by another tenant is also unavailable here.
        return !studentRepository.existsByAdmissionNumber(admissionNumber);
    }

    /** Current settings plus a preview of the next number. */
    @Transactional(readOnly = true)
    public SettingsResponse settings() {
        Long schoolId = TenantContext.requireSchoolId();
        Settings s = resolveSettings();

        return new SettingsResponse(
                s.prefix(), s.format(), s.startFrom(), s.includeYear(),
                s.yearFormat(), s.padding(),
                generateFor(schoolId, existingNumbers(schoolId), LocalDate.now()));
    }

    /** Writes the six settings back, leaving absent keys untouched. */
    @Transactional
    public SettingsResponse updateSettings(String prefix, String format, Integer startFrom,
                                           Boolean includeYear, String yearFormat, Integer padding) {
        if (prefix != null) {
            settingService.put(SETTING_PREFIX, prefix, SchoolSetting.TYPE_STRING, "admission", null);
        }
        if (format != null) {
            if (!FORMAT_SEQUENTIAL.equals(format) && !FORMAT_YEAR_SEQUENTIAL.equals(format)) {
                throw ApiExceptions.Validation.of("format", "The selected format is invalid.");
            }
            settingService.put(SETTING_FORMAT, format, SchoolSetting.TYPE_STRING, "admission", null);
        }
        if (startFrom != null) {
            settingService.put(SETTING_START_FROM, startFrom, SchoolSetting.TYPE_INTEGER, "admission", null);
        }
        if (includeYear != null) {
            // Stored as "1"/"0": PHP's (bool) cast treats the string "false" as
            // TRUE, so writing the word would silently enable the flag.
            settingService.put(SETTING_INCLUDE_YEAR, includeYear ? "1" : "0",
                    SchoolSetting.TYPE_BOOLEAN, "admission", null);
        }
        if (yearFormat != null) {
            settingService.put(SETTING_YEAR_FORMAT, yearFormat, SchoolSetting.TYPE_STRING, "admission", null);
        }
        if (padding != null) {
            settingService.put(SETTING_PADDING, padding, SchoolSetting.TYPE_INTEGER, "admission", null);
        }
        return settings();
    }

    /** Statistics used by the settings screen. */
    @Transactional(readOnly = true)
    public Map<String, Object> statistics() {
        Long schoolId = TenantContext.requireSchoolId();
        List<String> numbers = existingNumbers(schoolId);
        Settings s = resolveSettings();

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("total_assigned", numbers.size());
        stats.put("next_number", generateFor(schoolId, numbers, LocalDate.now()));
        stats.put("format", s.format());
        return stats;
    }

    // -------------------------------------------------------------------------

    /**
     * The generation loop.
     *
     * <p>Mirrors the source: derive the next sequence, pad it, and if the result is
     * already taken increment and retry — up to {@link #MAX_ATTEMPTS}.
     */
    private String generateFor(Long schoolId, List<String> taken, LocalDate today) {
        Settings s = resolveSettings();
        String yearSegment = s.yearSegment(today);
        int base = nextSequence(taken, s, today);

        for (int attempt = 0; attempt < MAX_ATTEMPTS; attempt++) {
            String candidate = s.prefix() + yearSegment + pad(base + attempt, s.padding());
            if (!taken.contains(candidate)) {
                return candidate;
            }
        }
        throw new ApiExceptions.BusinessRule(
                "Could not generate a unique admission number after " + MAX_ATTEMPTS + " attempts");
    }

    /**
     * Highest existing sequence + 1, floored at {@code start_from}.
     *
     * <p>Under {@code year_sequential} only numbers carrying the current year's
     * segment are considered, so the sequence restarts each year.
     */
    private int nextSequence(List<String> existing, Settings s, LocalDate today) {
        String yearSegment = s.yearSegment(today);

        // The source filters by created_at year for year_sequential. Matching on
        // the embedded year segment is equivalent for numbers this system issued
        // and, unlike created_at, also holds for imported records.
        boolean yearScoped = FORMAT_YEAR_SEQUENTIAL.equals(s.format());

        int max = 0;
        for (String number : existing) {
            if (yearScoped && !yearSegment.isEmpty()
                    && !number.startsWith(s.prefix() + yearSegment)) {
                continue;
            }
            max = Math.max(max, extractSequence(number, s.prefix(), yearScoped ? yearSegment : ""));
        }
        return Math.max(max + 1, s.startFrom());
    }

    /**
     * {@code extractSequenceNumber()} — strip the prefix, strip the year, and
     * return the numeric remainder, or 0 when what is left is not a number.
     */
    static int extractSequence(String admissionNumber, String prefix, String yearSegment) {
        if (admissionNumber == null) {
            return 0;
        }
        String remainder = admissionNumber;

        if (prefix != null && !prefix.isEmpty() && remainder.startsWith(prefix)) {
            remainder = remainder.substring(prefix.length());
        }
        if (yearSegment != null && !yearSegment.isEmpty() && remainder.startsWith(yearSegment)) {
            remainder = remainder.substring(yearSegment.length());
        }

        // PHP's is_numeric() then (int) cast. Leading zeros are fine.
        if (remainder.isEmpty() || !remainder.chars().allMatch(Character::isDigit)) {
            return 0;
        }
        try {
            return Integer.parseInt(remainder);
        } catch (NumberFormatException e) {
            return 0;   // longer than an int; treat as unusable, as PHP would overflow
        }
    }

    /** {@code str_pad($n, $length, '0', STR_PAD_LEFT)} — never truncates. */
    static String pad(int value, int length) {
        String s = String.valueOf(value);
        if (s.length() >= length) {
            return s;
        }
        return "0".repeat(length - s.length()) + s;
    }

    private Settings resolveSettings() {
        return new Settings(
                str(settingService.value(SETTING_PREFIX, ""), ""),
                str(settingService.value(SETTING_FORMAT, FORMAT_SEQUENTIAL), FORMAT_SEQUENTIAL),
                intOf(settingService.value(SETTING_START_FROM, 1), 1),
                boolOf(settingService.value(SETTING_INCLUDE_YEAR, false)),
                str(settingService.value(SETTING_YEAR_FORMAT, "YYYY"), "YYYY"),
                intOf(settingService.value(SETTING_PADDING, 4), 4));
    }

    private List<String> existingNumbers(Long schoolId) {
        return studentRepository.findBySchoolId(schoolId).stream()
                .map(s -> s.getAdmissionNumber())
                .filter(n -> n != null && !n.isBlank())
                .toList();
    }

    private static String str(Object value, String fallback) {
        return value == null ? fallback : String.valueOf(value);
    }

    private static int intOf(Object value, int fallback) {
        if (value instanceof Number n) {
            return n.intValue();
        }
        try {
            return value == null ? fallback : Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static boolean boolOf(Object value) {
        if (value instanceof Boolean b) {
            return b;
        }
        // Settings decode through SettingValueCodec, which applies PHP truthiness.
        return value != null && !"".equals(value) && !"0".equals(String.valueOf(value));
    }
}
