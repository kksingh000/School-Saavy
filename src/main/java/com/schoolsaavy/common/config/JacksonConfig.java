package com.schoolsaavy.common.config;

import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.databind.module.SimpleModule;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

/**
 * Date/time serialization tuned to match Laravel's JSON output exactly.
 *
 * <h2>What Laravel emits</h2>
 * Since Laravel 7, {@code Model::serializeDate()} routes through
 * {@code Carbon::toJSON()}, which produces ISO-8601 with <b>six</b> fractional
 * digits and a {@code Z} suffix:
 *
 * <pre>2026-08-18T09:30:00.000000Z</pre>
 *
 * Java's default ISO formatter instead <em>omits</em> trailing zero fractions
 * ({@code 2026-08-18T09:30:00Z}), which would silently change the contract for
 * any client parsing with a fixed format string. The serializers below pin the
 * fraction to six digits.
 *
 * <h2>Attributes not in {@code $casts}</h2>
 * Columns a model does not cast are returned by PDO as raw strings — a
 * {@code DATE} column arrives as {@code "2026-08-18"}, a {@code TIME} column as
 * {@code "09:30:00"}. Those map to {@link LocalDate} / {@link LocalTime} here and
 * serialize in the same bare form, rather than being promoted to full timestamps.
 *
 * <p>Per-field deviations (models that cast a date column to {@code datetime},
 * and therefore emit a full timestamp for a {@code DATE} column) are handled with
 * an explicit {@code @JsonFormat} on the individual DTO field as each module is
 * migrated.
 */
@Configuration
public class JacksonConfig {

    /** Carbon's {@code toJSON()} / {@code toISOString()} format. */
    public static final DateTimeFormatter LARAVEL_TIMESTAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss.SSSSSS'Z'");

    /** Format of an uncast MySQL {@code DATE} column. */
    public static final DateTimeFormatter LARAVEL_DATE =
            DateTimeFormatter.ofPattern("yyyy-MM-dd");

    /** Format of an uncast MySQL {@code TIME} column. */
    public static final DateTimeFormatter LARAVEL_TIME =
            DateTimeFormatter.ofPattern("HH:mm:ss");

    /** Format of an uncast MySQL {@code DATETIME} column. */
    public static final DateTimeFormatter LARAVEL_DATETIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Bean
    public Jackson2ObjectMapperBuilderCustomizer laravelDateTimeCustomizer() {
        return builder -> {
            SimpleModule module = new SimpleModule("laravel-datetime");
            module.addSerializer(Instant.class, new InstantSerializer());
            module.addSerializer(LocalDateTime.class, new LocalDateTimeSerializer());
            module.addSerializer(LocalDate.class, new LocalDateSerializer());
            module.addSerializer(LocalTime.class, new LocalTimeSerializer());
            builder.modulesToInstall(new JavaTimeModule(), module);
        };
    }

    /**
     * Cast timestamp attributes ({@code created_at}, {@code updated_at}, and
     * anything in {@code $casts => 'datetime'}) — full ISO-8601, UTC, six-digit
     * fraction.
     */
    static class InstantSerializer extends JsonSerializer<Instant> {
        @Override
        public void serialize(Instant value, JsonGenerator gen, SerializerProvider serializers)
                throws IOException {
            gen.writeString(LARAVEL_TIMESTAMP.format(value.atOffset(ZoneOffset.UTC)));
        }
    }

    /**
     * A {@link LocalDateTime} represents a wall-clock value read straight from a
     * {@code DATETIME} column with no cast, so it serializes in MySQL's own
     * {@code Y-m-d H:i:s} form rather than being reinterpreted as an instant.
     */
    static class LocalDateTimeSerializer extends JsonSerializer<LocalDateTime> {
        @Override
        public void serialize(LocalDateTime value, JsonGenerator gen, SerializerProvider serializers)
                throws IOException {
            gen.writeString(LARAVEL_DATETIME.format(value));
        }
    }

    static class LocalDateSerializer extends JsonSerializer<LocalDate> {
        @Override
        public void serialize(LocalDate value, JsonGenerator gen, SerializerProvider serializers)
                throws IOException {
            gen.writeString(LARAVEL_DATE.format(value));
        }
    }

    static class LocalTimeSerializer extends JsonSerializer<LocalTime> {
        @Override
        public void serialize(LocalTime value, JsonGenerator gen, SerializerProvider serializers)
                throws IOException {
            gen.writeString(LARAVEL_TIME.format(value));
        }
    }
}
