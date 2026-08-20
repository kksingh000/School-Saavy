package com.schoolsaavy.common.web;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.schoolsaavy.common.config.JacksonConfig;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Pins the success half of the API contract on the wire: envelope shapes, property
 * names, null handling, and date formats.
 *
 * <h2>Why over HTTP rather than by calling the serialiser</h2>
 * Because the contract is what a client receives, and between a record and a
 * response body sit content negotiation, the configured {@code ObjectMapper}, and
 * Spring's message converters. {@link JacksonConfig} registers custom serialisers
 * for four date types; a unit test on the record would pass whether or not that
 * configuration is ever applied.
 *
 * <h2>The formats being pinned</h2>
 * Laravel emits ISO-8601 with <b>six</b> fractional digits and a {@code Z}.
 * Java's default omits trailing zero fractions, producing
 * {@code 2026-08-18T09:30:00Z} where Laravel produced
 * {@code 2026-08-18T09:30:00.000000Z}. Any client parsing with a fixed format
 * string breaks on that difference, and nothing in a normal test would catch it —
 * both strings look like timestamps.
 */
class ResponseContractTest {

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        // The application's own ObjectMapper configuration, not a fresh default —
        // testing against a default mapper would prove nothing about what ships.
        Jackson2ObjectMapperBuilder builder = new Jackson2ObjectMapperBuilder();
        for (Jackson2ObjectMapperBuilderCustomizer customizer
                : List.of(new JacksonConfig().laravelDateTimeCustomizer())) {
            customizer.customize(builder);
        }
        ObjectMapper mapper = builder.build();

        mvc = MockMvcBuilders.standaloneSetup(new EnvelopeController())
                .setMessageConverters(new MappingJackson2HttpMessageConverter(mapper))
                .build();
    }

    record Dated(Instant timestamp, LocalDate date, LocalTime time, LocalDateTime dateTime) {
    }

    record Student(Long id, String name, String nickname) {
    }

    @RestController
    static class EnvelopeController {

        @GetMapping("/api-response")
        ApiResponse<Student> apiResponse() {
            return ApiResponse.success(new Student(7L, "Priya", null));
        }

        @GetMapping("/api-response-message")
        ApiResponse<Student> withMessage() {
            return ApiResponse.success(new Student(7L, "Priya", null), "Student retrieved");
        }

        @GetMapping("/api-response-null-data")
        ApiResponse<Student> nullData() {
            return ApiResponse.success(null);
        }

        @GetMapping("/simple-response")
        SimpleResponse<Student> simpleResponse() {
            return SimpleResponse.ok(new Student(7L, "Priya", null), "Loaded");
        }

        @GetMapping("/simple-fail")
        SimpleResponse<Void> simpleFail() {
            return SimpleResponse.fail("Could not load");
        }

        @GetMapping("/dated")
        Dated dated() {
            return new Dated(
                    Instant.parse("2026-08-18T09:30:00Z"),
                    LocalDate.of(2026, 8, 18),
                    LocalTime.of(9, 30),
                    LocalDateTime.of(2026, 8, 18, 9, 30));
        }

        @GetMapping("/dated-with-fraction")
        Dated fractional() {
            return new Dated(
                    Instant.parse("2026-08-18T09:30:00.123456Z"),
                    LocalDate.of(2026, 1, 5),
                    LocalTime.of(0, 0, 0),
                    LocalDateTime.of(2026, 1, 5, 0, 0, 0));
        }

        @GetMapping("/dated-null")
        Dated allNull() {
            return new Dated(null, null, null, null);
        }

        @GetMapping("/paginated")
        LaravelPage<Student> paginated() {
            return LaravelPage.of(
                    List.of(new Student(7L, "Priya", null)),
                    42, 15, 2,
                    "http://localhost/api/students",
                    Map.of("class_id", "3"));
        }

        @GetMapping("/empty-page")
        LaravelPage<Student> emptyPage() {
            return LaravelPage.of(List.of(), 0, 15, 1,
                    "http://localhost/api/students", Map.of());
        }
    }

    @Nested
    @DisplayName("The status/message/data envelope")
    class StatusEnvelope {

        @Test
        @DisplayName("keys are status, message, data — in that order")
        void shape() throws Exception {
            mvc.perform(get("/api-response"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("success"))
                    .andExpect(jsonPath("$.message").value("Success"))
                    .andExpect(jsonPath("$.data.id").value(7))
                    .andExpect(jsonPath("$.length()").value(3));
        }

        @Test
        @DisplayName("a supplied message replaces the default")
        void customMessage() throws Exception {
            mvc.perform(get("/api-response-message"))
                    .andExpect(jsonPath("$.message").value("Student retrieved"));
        }

        @Test
        @DisplayName("data is present as null rather than omitted")
        void nullDataIsPresent() throws Exception {
            // JsonInclude.ALWAYS, deliberately: a client reading response.data
            // gets null, not undefined. Omitting the key is a different contract.
            mvc.perform(get("/api-response-null-data"))
                    .andExpect(jsonPath("$.data").hasJsonPath())
                    .andExpect(jsonPath("$.data").value(org.hamcrest.Matchers.nullValue()))
                    .andExpect(jsonPath("$.status").value("success"))
                    .andExpect(jsonPath("$.length()").value(3));
        }

        @Test
        @DisplayName("a null field inside data is present as null")
        void nullFieldPresent() throws Exception {
            // PHP's json_encode emits every attribute including nulls. A client
            // iterating keys sees a different object if Java omits them.
            mvc.perform(get("/api-response"))
                    .andExpect(jsonPath("$.data.nickname").hasJsonPath())
                    .andExpect(jsonPath("$.data.nickname").value(org.hamcrest.Matchers.nullValue()))
                    .andExpect(jsonPath("$.data.name").value("Priya"))
                    .andExpect(jsonPath("$.data.length()").value(3));
        }
    }

    @Nested
    @DisplayName("The success/data/message envelope")
    class SuccessEnvelope {

        @Test
        @DisplayName("uses a boolean success, not a status string")
        void shape() throws Exception {
            // The second of the source's four coexisting envelopes. Both are live
            // contracts; converging them would break one set of clients.
            mvc.perform(get("/simple-response"))
                    .andExpect(jsonPath("$.success").value(true))
                    .andExpect(jsonPath("$.data.name").value("Priya"))
                    .andExpect(jsonPath("$.message").value("Loaded"));
        }

        @Test
        @DisplayName("a failure is success:false with a 200-shaped body")
        void failure() throws Exception {
            mvc.perform(get("/simple-fail"))
                    .andExpect(jsonPath("$.success").value(false))
                    .andExpect(jsonPath("$.message").value("Could not load"));
        }
    }

    @Nested
    @DisplayName("Dates match Carbon, not Java's defaults")
    class Dates {

        @Test
        @DisplayName("a timestamp keeps six fractional digits and a Z")
        void sixDigitFraction() throws Exception {
            // Java's ISO formatter emits 2026-08-18T09:30:00Z for this value —
            // no fraction at all. A client with a fixed format string breaks.
            mvc.perform(get("/dated"))
                    .andExpect(jsonPath("$.timestamp").value("2026-08-18T09:30:00.000000Z"));
        }

        @Test
        @DisplayName("a non-zero fraction is preserved to microseconds")
        void preservesFraction() throws Exception {
            mvc.perform(get("/dated-with-fraction"))
                    .andExpect(jsonPath("$.timestamp").value("2026-08-18T09:30:00.123456Z"));
        }

        @Test
        @DisplayName("an uncast DATE column stays a bare date")
        void bareDate() throws Exception {
            // Not promoted to a timestamp: PDO hands back "2026-08-18" for a DATE
            // column the model does not cast, and that is what clients receive.
            mvc.perform(get("/dated"))
                    .andExpect(jsonPath("$.date").value("2026-08-18"));
        }

        @Test
        @DisplayName("an uncast TIME column stays a bare time with seconds")
        void bareTime() throws Exception {
            // "09:30:00", not "09:30" — MySQL always includes seconds.
            mvc.perform(get("/dated"))
                    .andExpect(jsonPath("$.time").value("09:30:00"));
        }

        @Test
        @DisplayName("an uncast DATETIME uses MySQL's space separator, not T")
        void mysqlDateTime() throws Exception {
            // The distinction that matters: a cast attribute becomes an ISO
            // timestamp, an uncast one stays in MySQL's Y-m-d H:i:s form.
            mvc.perform(get("/dated"))
                    .andExpect(jsonPath("$.dateTime").value("2026-08-18 09:30:00"));
        }

        @Test
        @DisplayName("midnight and single-digit months keep their padding")
        void padding() throws Exception {
            // "2026-01-05", not "2026-1-5"; "00:00:00", not "0:00".
            mvc.perform(get("/dated-with-fraction"))
                    .andExpect(jsonPath("$.date").value("2026-01-05"))
                    .andExpect(jsonPath("$.time").value("00:00:00"))
                    .andExpect(jsonPath("$.dateTime").value("2026-01-05 00:00:00"));
        }

        @Test
        @DisplayName("nulls stay null rather than becoming an epoch")
        void nulls() throws Exception {
            mvc.perform(get("/dated-null"))
                    .andExpect(jsonPath("$.timestamp").hasJsonPath())
                    .andExpect(jsonPath("$.timestamp").value(org.hamcrest.Matchers.nullValue()))
                    .andExpect(jsonPath("$.date").value(org.hamcrest.Matchers.nullValue()))
                    .andExpect(jsonPath("$.time").value(org.hamcrest.Matchers.nullValue()))
                    .andExpect(jsonPath("$.dateTime").value(org.hamcrest.Matchers.nullValue()));
        }

        @Test
        @DisplayName("no date is ever emitted as a numeric epoch")
        void neverNumeric() throws Exception {
            // WRITE_DATES_AS_TIMESTAMPS is Jackson's default and would turn every
            // date into a number, breaking every consumer at once.
            mvc.perform(get("/dated"))
                    .andExpect(jsonPath("$.timestamp").isString())
                    .andExpect(jsonPath("$.date").isString())
                    .andExpect(jsonPath("$.time").isString())
                    .andExpect(jsonPath("$.dateTime").isString());
        }
    }

    @Nested
    @DisplayName("The paginator, on the wire")
    class Pagination {

        @Test
        @DisplayName("all 13 of Laravel's keys are present")
        void thirteenKeys() throws Exception {
            // LengthAwarePaginator::toArray(). A missing key is a client crash;
            // an extra one is a contract change. LaravelPageTest covers the values,
            // this covers that serialisation preserves them.
            mvc.perform(get("/paginated"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.length()").value(13))
                    .andExpect(jsonPath("$.current_page").value(2))
                    .andExpect(jsonPath("$.per_page").value(15))
                    .andExpect(jsonPath("$.total").value(42))
                    .andExpect(jsonPath("$.last_page").value(3))
                    .andExpect(jsonPath("$.from").value(16))
                    .andExpect(jsonPath("$.to").value(16))
                    .andExpect(jsonPath("$.data[0].name").value("Priya"));
        }

        @Test
        @DisplayName("keys are snake_case, not camelCase")
        void snakeCase() throws Exception {
            // Jackson's default would emit currentPage/perPage/lastPageUrl.
            mvc.perform(get("/paginated"))
                    .andExpect(jsonPath("$.currentPage").doesNotHaveJsonPath())
                    .andExpect(jsonPath("$.perPage").doesNotHaveJsonPath())
                    .andExpect(jsonPath("$.last_page_url").hasJsonPath())
                    .andExpect(jsonPath("$.first_page_url").hasJsonPath())
                    .andExpect(jsonPath("$.next_page_url").hasJsonPath())
                    .andExpect(jsonPath("$.prev_page_url").hasJsonPath());
        }

        @Test
        @DisplayName("page URLs carry the other query parameters forward")
        void preservesQuery() throws Exception {
            // A filtered list whose "next page" link drops the filter silently
            // returns the wrong rows — and looks like it worked.
            mvc.perform(get("/paginated"))
                    .andExpect(jsonPath("$.next_page_url")
                            .value(org.hamcrest.Matchers.containsString("class_id=3")))
                    .andExpect(jsonPath("$.next_page_url")
                            .value(org.hamcrest.Matchers.containsString("page=3")));
        }

        @Test
        @DisplayName("an empty result still has every key, with from/to null")
        void emptyPage() throws Exception {
            // Laravel emits null for from/to on an empty page, not 0.
            mvc.perform(get("/empty-page"))
                    .andExpect(jsonPath("$.length()").value(13))
                    .andExpect(jsonPath("$.total").value(0))
                    .andExpect(jsonPath("$.data").isArray())
                    .andExpect(jsonPath("$.data.length()").value(0))
                    .andExpect(jsonPath("$.from").value(org.hamcrest.Matchers.nullValue()))
                    .andExpect(jsonPath("$.to").value(org.hamcrest.Matchers.nullValue()));
        }

        @Test
        @DisplayName("links is a list of {url, label, active}")
        void links() throws Exception {
            mvc.perform(get("/paginated"))
                    .andExpect(jsonPath("$.links").isArray())
                    .andExpect(jsonPath("$.links[0].label").exists())
                    .andExpect(jsonPath("$.links[0].active").isBoolean())
                    .andExpect(jsonPath("$.links[0].length()").value(3));
        }
    }
}
