package com.schoolsaavy.common.persistence;

import com.schoolsaavy.identity.domain.Gender;
import com.schoolsaavy.identity.domain.UserType;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;

/**
 * JPA converters for MySQL {@code ENUM} columns.
 *
 * <p>{@code @Enumerated(EnumType.STRING)} would persist Java constant names
 * ({@code SUPER_ADMIN}), but the columns hold Laravel's lower_snake_case values
 * ({@code super_admin}). Every enum column in this schema therefore needs an
 * explicit converter rather than the built-in strategy.
 *
 * <p>Converters are <em>not</em> {@code autoApply = true}: several enums share the
 * same Java type across columns with different value sets, so application is
 * explicit via {@code @Convert} on each field.
 */
public final class EnumConverters {

    private EnumConverters() {
    }

    @Converter
    public static class UserTypeConverter implements AttributeConverter<UserType, String> {
        @Override
        public String convertToDatabaseColumn(UserType attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public UserType convertToEntityAttribute(String dbData) {
            return UserType.parse(dbData).orElse(null);
        }
    }

    @Converter
    public static class GenderConverter implements AttributeConverter<Gender, String> {
        @Override
        public String convertToDatabaseColumn(Gender attribute) {
            return attribute == null ? null : attribute.getValue();
        }

        @Override
        public Gender convertToEntityAttribute(String dbData) {
            return Gender.parse(dbData).orElse(null);
        }
    }
}
