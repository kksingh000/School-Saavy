package com.schoolsaavy.common.web;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;

/**
 * Envelope <b>Style B</b>, error form — {@code BaseController::errorResponse()}:
 *
 * <pre>{@code
 * $response = [
 *     'status'  => 'error',
 *     'message' => $message,   // default 'Error'
 * ];
 * if ($errors) {                 // note: PHP truthiness, so [] and '' are skipped too
 *     $response['errors'] = $errors;
 * }
 * return response()->json($response, $code);
 * }</pre>
 *
 * <p>Structurally distinct from {@link ApiResponse}: the error body has
 * <strong>no {@code data} key at all</strong>, and {@code errors} appears only
 * when a payload was supplied. Merging the two into one type would emit
 * {@code "data": null} on every error and change the contract.
 */
@JsonPropertyOrder({"status", "message", "errors"})
public record ApiErrorResponse(
        @JsonProperty("status") String status,
        @JsonProperty("message") String message,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @JsonProperty("errors") Object errors
) {

    public static final String ERROR = "error";

    /** PHP default parameter: {@code string $message = 'Error'}. */
    public static final String DEFAULT_MESSAGE = "Error";

    public static ApiErrorResponse of(String message) {
        return new ApiErrorResponse(ERROR, message, null);
    }

    public static ApiErrorResponse of(String message, Object errors) {
        return new ApiErrorResponse(ERROR, message, errors);
    }
}
