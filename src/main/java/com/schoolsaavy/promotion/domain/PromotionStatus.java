package com.schoolsaavy.promotion.domain;

import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;
import com.schoolsaavy.common.exception.ApiExceptions;

import java.util.Arrays;

/** {@code student_promotions.promotion_status}. <p>Seven values, but only four are ever written by the evaluation path: {@code pending}, {@code promoted}, {@code conditionally_promoted} and {@code failed}. {@code transferred}, {@code graduated} and {@code withdrawn} describe a student leaving rather than a decision about them, and nothing in the source sets them (A45). */
public enum PromotionStatus {

    PENDING("pending"),
    PROMOTED("promoted"),
    CONDITIONALLY_PROMOTED("conditionally_promoted"),
    FAILED("failed"),
    TRANSFERRED("transferred"),
    GRADUATED("graduated"),
    WITHDRAWN("withdrawn");

    private final String value;

    PromotionStatus(String value) {
        this.value = value;
    }

    @JsonValue
    public String getValue() {
        return value;
    }

    @JsonCreator
    public static PromotionStatus fromValue(String value) {
        if (value == null) {
            return PENDING;
        }
        return Arrays.stream(values())
                .filter(v -> v.value.equalsIgnoreCase(value))
                .findFirst()
                .orElseThrow(() -> ApiExceptions.Validation.of(
                        "promotion_status", "The selected promotion status is invalid."));
    }

    /**
     * Persists {@code getValue()} rather than {@code name()}.
     *
     * <p>{@code @Enumerated(EnumType.STRING)} would store the Java constant name,
     * which is not what the column holds — see {@code EnumConverters} for why every
     * enum column in this schema needs one of these.
     */
    @Converter
    public static class PromotionStatusConverter implements AttributeConverter<PromotionStatus, String> {

        @Override
        public String convertToDatabaseColumn(PromotionStatus attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public PromotionStatus convertToEntityAttribute(String dbData) {
            // Null stays null: fromValue() substitutes a default for absent input,
            // which is right for request parsing and wrong for a nullable column.
            return dbData == null ? null : fromValue(dbData);
        }
    }
}
