package com.schoolsaavy.communication.firebase;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins the FCM HTTP v1 payload.
 *
 * <p>The shape is dictated by Google's API and by what the mobile client expects,
 * so these assertions are on the serialised JSON rather than on the record — a
 * renamed field would break real devices, silently.
 */
class FcmMessageTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static JsonNode json(FcmMessage message) {
        return MAPPER.valueToTree(message);
    }

    private static FcmMessage sample(Map<String, ?> data) {
        return FcmMessage.forToken("device-token-abc", "Fee due", "₹5,000 due on 20 Aug", data);
    }

    @Nested
    @DisplayName("Envelope")
    class Envelope {

        @Test
        @DisplayName("everything is nested under a single 'message' key")
        void wrappedInMessage() {
            JsonNode node = json(sample(Map.of()));

            assertThat(node.has("message")).isTrue();
            assertThat(node.size()).isEqualTo(1);
        }

        @Test
        @DisplayName("carries the token, title and body")
        void coreFields() {
            JsonNode message = json(sample(Map.of())).get("message");

            assertThat(message.get("token").asText()).isEqualTo("device-token-abc");
            assertThat(message.get("notification").get("title").asText()).isEqualTo("Fee due");
            assertThat(message.get("notification").get("body").asText())
                    .isEqualTo("₹5,000 due on 20 Aug");
        }

        @Test
        @DisplayName("a null title or body becomes an empty string, not null")
        void nullsBecomeEmpty() {
            JsonNode message = json(FcmMessage.forToken("t", null, null, Map.of())).get("message");

            // FCM rejects null notification fields.
            assertThat(message.get("notification").get("title").asText()).isEmpty();
            assertThat(message.get("notification").get("body").asText()).isEmpty();
        }

        @Test
        @DisplayName("sets the Android channel, sound and high priority")
        void androidBlock() {
            JsonNode android = json(sample(Map.of())).get("message").get("android");

            assertThat(android.get("priority").asText()).isEqualTo("high");
            assertThat(android.get("notification").get("channel_id").asText()).isEqualTo("default");
            assertThat(android.get("notification").get("sound").asText()).isEqualTo("default");
        }

        @Test
        @DisplayName("sets the APNs priority header and aps payload")
        void apnsBlock() {
            JsonNode apns = json(sample(Map.of())).get("message").get("apns");

            assertThat(apns.get("headers").get("apns-priority").asText()).isEqualTo("10");

            JsonNode aps = apns.get("payload").get("aps");
            assertThat(aps.get("sound").asText()).isEqualTo("default");
            assertThat(aps.get("badge").asInt()).isEqualTo(1);
            assertThat(aps.get("category").asText()).isEqualTo("GENERAL");
        }

        @Test
        @DisplayName("tags the send with the analytics label")
        void analyticsLabel() {
            JsonNode options = json(sample(Map.of())).get("message").get("fcm_options");

            assertThat(options.get("analytics_label").asText()).isEqualTo("schoolsaavy_notification");
        }
    }

    @Nested
    @DisplayName("Data block")
    class Data {

        @Test
        @DisplayName("every value is stringified — FCM rejects non-strings")
        void valuesAreStrings() {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("notification_id", 42L);
            data.put("count", 3);
            data.put("urgent", true);

            JsonNode block = json(sample(data)).get("message").get("data");

            assertThat(block.get("notification_id").isTextual()).isTrue();
            assertThat(block.get("notification_id").asText()).isEqualTo("42");
            assertThat(block.get("count").asText()).isEqualTo("3");
            assertThat(block.get("urgent").asText()).isEqualTo("true");
        }

        @Test
        @DisplayName("null values are dropped rather than sent as 'null'")
        void nullsDropped() {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("present", "yes");
            data.put("absent", null);

            JsonNode block = json(sample(data)).get("message").get("data");

            assertThat(block.has("present")).isTrue();
            assertThat(block.has("absent"))
                    .as("a literal \"null\" string would be worse than omitting the key")
                    .isFalse();
        }

        @Test
        @DisplayName("click_action is added when priority is present and it is not")
        void clickActionAdded() {
            JsonNode block = json(sample(Map.of("priority", "high"))).get("message").get("data");

            assertThat(block.get("click_action").asText()).isEqualTo("FLUTTER_NOTIFICATION_CLICK");
        }

        @Test
        @DisplayName("click_action is NOT added when priority is absent")
        void clickActionRequiresPriority() {
            JsonNode block = json(sample(Map.of("type", "fee"))).get("message").get("data");

            // An odd condition, but the source's — reproduced rather than tidied.
            assertThat(block.has("click_action")).isFalse();
        }

        @Test
        @DisplayName("an existing click_action is not overwritten")
        void clickActionPreserved() {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("priority", "high");
            data.put("click_action", "CUSTOM_ACTION");

            JsonNode block = json(sample(data)).get("message").get("data");

            assertThat(block.get("click_action").asText()).isEqualTo("CUSTOM_ACTION");
        }

        @Test
        @DisplayName("a null data map yields an empty block, not a failure")
        void nullData() {
            JsonNode block = json(sample(null)).get("message").get("data");

            assertThat(block.isObject()).isTrue();
            assertThat(block.size()).isZero();
        }

        @Test
        @DisplayName("key order is preserved so identical sends serialise identically")
        void keyOrderStable() {
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("z", 1);
            data.put("a", 2);
            data.put("m", 3);

            var stringified = FcmMessage.stringifyValues(data);

            assertThat(stringified.keySet()).containsExactly("z", "a", "m");
        }
    }
}
