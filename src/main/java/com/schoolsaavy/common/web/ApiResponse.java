package com.schoolsaavy.common.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * Envelope <b>Style B</b>, success form — {@code BaseController::successResponse()}:
 *
 * <pre>{@code
 * return response()->json([
 *     'status'  => 'success',
 *     'message' => $message,   // default 'Success'
 *     'data'    => $data,      // default null, ALWAYS emitted
 * ], $code);
 * }</pre>
 *
 * 35 of the 43 controllers extend {@code BaseController} and call this helper
 * 306 times, making it the dominant response shape in the API. Reproduced exactly:
 *
 * <ul>
 *   <li>key order {@code status}, {@code message}, {@code data} — <em>not</em>
 *       {@code status}, {@code data}, {@code message};</li>
 *   <li>{@code data} is <strong>always present</strong>, emitted as {@code null}
 *       rather than omitted, so clients testing for the key behave identically.</li>
 * </ul>
 *
 * <p>The error form has a structurally different body (no {@code data} key at all)
 * and lives in {@link ApiErrorResponse}. Style C lives in {@link SimpleResponse}.
 * The three styles are deliberately not unified — see DECISIONS.md D-013.
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
@JsonPropertyOrder({"status", "message", "data"})
public record ApiResponse<T>(
        @JsonProperty("status") String status,
        @JsonProperty("message") String message,
        @JsonProperty("data") T data
) {

    public static final String SUCCESS = "success";

    /** PHP default parameter: {@code string $message = 'Success'}. */
    public static final String DEFAULT_MESSAGE = "Success";

    public static <T> ApiResponse<T> success(T data, String message) {
        return new ApiResponse<>(SUCCESS, message, data);
    }

    public static <T> ApiResponse<T> success(T data) {
        return new ApiResponse<>(SUCCESS, DEFAULT_MESSAGE, data);
    }

    /** Success carrying no payload; {@code data} is still emitted, as {@code null}. */
    public static ApiResponse<Object> message(String message) {
        return new ApiResponse<>(SUCCESS, message, null);
    }
}
