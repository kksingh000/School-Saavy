package com.schoolsaavy.platform.api.dto;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.Pattern;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;

/**
 * Payloads for {@code /api/modules/*}.
 *
 * <h2>Prices are strings, not numbers</h2>
 * {@code Module} casts {@code monthly_price} and {@code yearly_price} with
 * {@code decimal:2}. Laravel's decimal cast runs the value through
 * {@code number_format($value, 2, '.', '')}, which returns a <strong>string</strong> —
 * so the JSON carries {@code "monthly_price": "499.00"}, not {@code 499.0}.
 * Emitting a JSON number here would break any client doing a strict comparison or
 * feeding the value straight into a formatter.
 */
public final class ModuleDtos {

    private ModuleDtos() {
    }

    /** {@code ModuleResource}. */
    @JsonPropertyOrder({
            "id", "name", "slug", "description", "monthly_price", "yearly_price",
            "features", "is_active", "sort_order", "subscription", "created_at", "updated_at"
    })
    public record ModuleResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("name") String name,
            @JsonProperty("slug") String slug,
            @JsonProperty("description") String description,
            @JsonProperty("monthly_price") String monthlyPrice,
            @JsonProperty("yearly_price") String yearlyPrice,
            @JsonProperty("features") JsonNode features,
            @JsonProperty("is_active") boolean active,
            @JsonProperty("sort_order") int sortOrder,

            // whenLoaded on the pivot: present only on the school-modules endpoint.
            @JsonInclude(JsonInclude.Include.NON_NULL)
            @JsonProperty("subscription") SubscriptionResponse subscription,

            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {}

    /** The {@code subscription} block, built from the {@code school_modules} pivot. */
    @JsonPropertyOrder({"activated_at", "expires_at", "status", "settings"})
    public record SubscriptionResponse(
            @JsonProperty("activated_at") LocalDate activatedAt,
            @JsonProperty("expires_at") LocalDate expiresAt,
            @JsonProperty("status") String status,
            @JsonProperty("settings") JsonNode settings
    ) {}

    /**
     * The trimmed shape returned by {@code getModulePricing()}, which selects an
     * explicit column list and therefore omits {@code is_active},
     * {@code sort_order} and the timestamps.
     */
    @JsonPropertyOrder({"id", "name", "slug", "description", "monthly_price", "yearly_price", "features"})
    public record ModulePricingResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("name") String name,
            @JsonProperty("slug") String slug,
            @JsonProperty("description") String description,
            @JsonProperty("monthly_price") String monthlyPrice,
            @JsonProperty("yearly_price") String yearlyPrice,
            @JsonProperty("features") JsonNode features
    ) {}

    /**
     * Body of {@code POST /api/modules/{id}/activate}.
     *
     * <p>{@code expires_at} is {@code nullable|date|after:today}; when omitted the
     * service derives it from {@code subscription_type} (+1 month or +12 months).
     */
    public record ActivateModuleRequest(
            @Pattern(regexp = "monthly|yearly", message = "The selected subscription type is invalid.")
            @JsonProperty("subscription_type") String subscriptionType,
            @JsonProperty("expires_at") LocalDate expiresAt,
            @JsonProperty("settings") JsonNode settings
    ) {}

    /** Result of {@code POST /api/modules/activate-all}. */
    @JsonPropertyOrder({"activated_modules_count", "subscription_type", "expires_at"})
    public record ActivateAllResponse(
            @JsonProperty("activated_modules_count") int activatedModulesCount,
            @JsonProperty("subscription_type") String subscriptionType,
            @JsonProperty("expires_at") LocalDate expiresAt
    ) {}

    /**
     * Formats a decimal the way Laravel's {@code decimal:2} cast does.
     *
     * <p>{@code number_format($v, 2, '.', '')} — always two places, no thousands
     * separator, half-up rounding. A null column yields null rather than
     * {@code "0.00"}, matching PHP's null passthrough.
     */
    public static String toDecimalString(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP).toPlainString();
    }
}
