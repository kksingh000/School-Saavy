package com.schoolsaavy.communication.firebase;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * The FCM HTTP v1 message body, built to match {@code FirebaseService::buildMessage()}
 * field for field.
 *
 * <p>Modelled as records rather than a nested map so the payload is checked at
 * compile time. The shape is fixed by Google's API, not by us, so it is reproduced
 * exactly — including the Android channel, the APNs badge and category, and the
 * {@code analytics_label} the source tags every send with.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record FcmMessage(@JsonProperty("message") Payload message) {

    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Payload(
            @JsonProperty("token") String token,
            @JsonProperty("notification") Notification notification,
            @JsonProperty("data") Map<String, String> data,
            @JsonProperty("android") Android android,
            @JsonProperty("apns") Apns apns,
            @JsonProperty("fcm_options") FcmOptions fcmOptions
    ) {}

    public record Notification(
            @JsonProperty("title") String title,
            @JsonProperty("body") String body
    ) {}

    public record Android(
            @JsonProperty("priority") String priority,
            @JsonProperty("notification") AndroidNotification notification
    ) {}

    public record AndroidNotification(
            @JsonProperty("channel_id") String channelId,
            @JsonProperty("sound") String sound
    ) {}

    public record Apns(
            @JsonProperty("headers") Map<String, String> headers,
            @JsonProperty("payload") Map<String, Object> payload
    ) {}

    public record FcmOptions(@JsonProperty("analytics_label") String analyticsLabel) {}

    /**
     * Builds the message for one device.
     *
     * <p>Every {@code data} value is stringified: FCM rejects a data payload with
     * non-string values, which is what the source's {@code convertDataToStrings()}
     * guards against.
     *
     * <p>The source adds {@code click_action: FLUTTER_NOTIFICATION_CLICK} only when
     * the data already carries a {@code priority} key and no {@code click_action} —
     * an odd condition, but reproduced, because the mobile client keys its tap
     * handling off it.
     */
    public static FcmMessage forToken(String token, String title, String body,
                                      Map<String, ?> data) {
        Map<String, String> cleanData = stringifyValues(data);

        if (cleanData.containsKey("priority") && !cleanData.containsKey("click_action")) {
            cleanData.put("click_action", "FLUTTER_NOTIFICATION_CLICK");
        }

        return new FcmMessage(new Payload(
                token,
                new Notification(title == null ? "" : title, body == null ? "" : body),
                cleanData,
                new Android("high", new AndroidNotification("default", "default")),
                new Apns(
                        Map.of("apns-priority", "10"),
                        Map.of("aps", new LinkedHashMap<>(Map.of(
                                "sound", "default",
                                "badge", 1,
                                "category", "GENERAL")))),
                new FcmOptions("schoolsaavy_notification")));
    }

    /**
     * Renders every value as a string, dropping nulls.
     *
     * <p>Ports {@code convertDataToStrings()}. Insertion order is preserved so two
     * sends of the same notification produce byte-identical payloads, which makes
     * them comparable in logs.
     */
    static Map<String, String> stringifyValues(Map<String, ?> data) {
        Map<String, String> clean = new LinkedHashMap<>();
        if (data == null) {
            return clean;
        }
        data.forEach((key, value) -> {
            if (value != null) {
                clean.put(key, String.valueOf(value));
            }
        });
        return clean;
    }
}
