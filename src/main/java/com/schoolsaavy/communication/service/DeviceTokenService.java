package com.schoolsaavy.communication.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.communication.domain.UserDeviceToken;
import com.schoolsaavy.communication.repository.UserDeviceTokenRepository;
import com.schoolsaavy.identity.domain.User;
import com.schoolsaavy.identity.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Registration and retirement of push-notification devices.
 *
 * <p>Backs {@code POST device/register-token} and {@code POST device/deactivate-token},
 * which sit outside the school-scoped middleware — a user registers a device
 * against their account, not against a tenant.
 */
@Service
public class DeviceTokenService {

    private static final Logger log = LoggerFactory.getLogger(DeviceTokenService.class);

    private final UserDeviceTokenRepository repository;
    private final UserRepository users;

    public DeviceTokenService(UserDeviceTokenRepository repository, UserRepository users) {
        this.repository = repository;
        this.users = users;
    }

    @JsonPropertyOrder({"id", "device_id", "device_type", "device_name", "app_version",
            "is_active", "last_used_at", "created_at", "updated_at"})
    public record DeviceResponse(
            @JsonProperty("id") Long id,
            @JsonProperty("device_id") String deviceId,
            @JsonProperty("device_type") String deviceType,
            @JsonProperty("device_name") String deviceName,
            @JsonProperty("app_version") String appVersion,
            @JsonProperty("is_active") boolean active,
            @JsonProperty("last_used_at") LocalDateTime lastUsedAt,
            @JsonProperty("created_at") Instant createdAt,
            @JsonProperty("updated_at") Instant updatedAt
    ) {}

    public record RegisterInput(
            String deviceId, String firebaseToken,
            String deviceType, String appVersion, String deviceName
    ) {}

    /**
     * Registers a device, or updates it if this user already registered it.
     *
     * <p>The unique key is {@code (user_id, device_id)}, so an upsert is the only
     * correct shape — a plain insert would violate it on every app restart.
     *
     * <p>Re-registering reactivates a device the user had switched off. That is
     * deliberate: sending the token again is an explicit request to receive
     * notifications on it.
     */
    @Transactional
    public DeviceResponse register(Long userId, RegisterInput input) {
        if (input.deviceId() == null || input.deviceId().isBlank()) {
            throw ApiExceptions.Validation.of("device_id", "The device id field is required.");
        }
        if (input.firebaseToken() == null || input.firebaseToken().isBlank()) {
            throw ApiExceptions.Validation.of("firebase_token", "The firebase token field is required.");
        }

        UserDeviceToken device = repository
                .findByUserIdAndDeviceId(userId, input.deviceId())
                .orElseGet(() -> {
                    User user = users.findById(userId).orElseThrow(
                            () -> new ApiExceptions.ResourceNotFound("App\\Models\\User", userId));
                    UserDeviceToken fresh = new UserDeviceToken();
                    fresh.setUser(user);
                    fresh.setDeviceId(input.deviceId());
                    return fresh;
                });

        device.refresh(input.firebaseToken(), input.deviceType(),
                input.appVersion(), input.deviceName());

        return toResponse(repository.save(device));
    }

    /**
     * Switches a device off.
     *
     * <p>Deactivates rather than deletes: the delivery history references the
     * token, and a user who turns notifications off often turns them back on.
     */
    @Transactional
    public boolean deactivate(Long userId, String deviceId) {
        int updated = repository.deactivate(userId, deviceId);
        if (updated == 0) {
            log.debug("No active device {} for user {} to deactivate", deviceId, userId);
        }
        return updated > 0;
    }

    @Transactional(readOnly = true)
    public List<DeviceResponse> listActive(Long userId) {
        return repository.findByUserIdAndActiveTrue(userId).stream()
                .map(DeviceTokenService::toResponse)
                .toList();
    }

    /**
     * The response deliberately omits {@code firebase_token}.
     *
     * <p>It is a credential for pushing to that device; echoing it back to a
     * client that already knows it adds nothing and puts it in logs and proxies.
     */
    private static DeviceResponse toResponse(UserDeviceToken d) {
        return new DeviceResponse(
                d.getId(), d.getDeviceId(), d.getDeviceType(), d.getDeviceName(),
                d.getAppVersion(), d.isActive(), d.getLastUsedAt(),
                d.getCreatedAt(), d.getUpdatedAt());
    }
}
