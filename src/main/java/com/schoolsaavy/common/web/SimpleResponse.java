package com.schoolsaavy.common.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * Envelope <b>Style C</b> — {@code {"success": false, "message": "..."}}.
 *
 * <p>Emitted by the PHP {@code CheckUserType} middleware and a handful of
 * controllers. Kept distinct from {@link ApiResponse} because clients branch on
 * the presence of {@code success} versus {@code status}.
 */
@JsonPropertyOrder({"success", "data", "message"})
public record SimpleResponse<T>(
        @JsonProperty("success") boolean success,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @JsonProperty("data") T data,
        @JsonProperty("message") String message
) {

    public static <T> SimpleResponse<T> ok(T data, String message) {
        return new SimpleResponse<>(true, data, message);
    }

    public static SimpleResponse<Void> ok(String message) {
        return new SimpleResponse<>(true, null, message);
    }

    public static SimpleResponse<Void> fail(String message) {
        return new SimpleResponse<>(false, null, message);
    }
}
