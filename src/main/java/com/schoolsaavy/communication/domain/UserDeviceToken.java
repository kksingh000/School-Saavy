package com.schoolsaavy.communication.domain;

import com.schoolsaavy.common.persistence.BaseEntity;
import com.schoolsaavy.identity.domain.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/**
 * {@code user_device_tokens} — a device registered for push notifications.
 *
 * <p>The unique key is {@code (user_id, device_id)}, so one user may register
 * many devices, and registering the same device again updates the existing row
 * rather than inserting a duplicate.
 *
 * <p>A standalone {@code UNIQUE} on {@code device_id} existed until migration
 * {@code 2025_10_15_173412} dropped it. That constraint meant two users could
 * never share a device — a real problem for a shared family tablet, which is
 * presumably why it went.
 *
 * <p>No soft-delete column: deactivation is {@code is_active = false}, and rows
 * are never removed. Queries for a user's reachable devices must therefore filter
 * on that flag rather than assume a row's presence means it is active.
 */
@Entity
@Table(name = "user_device_tokens")
public class UserDeviceToken extends BaseEntity {

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    /** The app's own stable identifier for the handset. */
    @Column(name = "device_id", nullable = false)
    private String deviceId;

    /**
     * The FCM registration token.
     *
     * <p>Rotates: Firebase reissues it on reinstall, restore and periodically.
     * The app is expected to re-register, which updates this column in place.
     */
    @Column(name = "firebase_token", nullable = false)
    private String firebaseToken;

    @Column(name = "device_type")
    private String deviceType;

    @Column(name = "app_version")
    private String appVersion;

    @Column(name = "device_name")
    private String deviceName;

    @Column(name = "is_active", nullable = false)
    private boolean active = true;

    @Column(name = "last_used_at")
    private LocalDateTime lastUsedAt;

    public UserDeviceToken() {
    }

    /**
     * Applies a re-registration to an existing row.
     *
     * <p>Reactivates the device: a user who deactivated notifications and then
     * registers again plainly wants them back on.
     */
    public void refresh(String firebaseToken, String deviceType,
                        String appVersion, String deviceName) {
        this.firebaseToken = firebaseToken;
        this.deviceType = deviceType;
        this.appVersion = appVersion;
        this.deviceName = deviceName;
        this.active = true;
        this.lastUsedAt = LocalDateTime.now();
    }

    public void deactivate() {
        this.active = false;
    }

    public User getUser() { return user; }

    public void setUser(User user) { this.user = user; }

    public String getDeviceId() { return deviceId; }

    public void setDeviceId(String deviceId) { this.deviceId = deviceId; }

    public String getFirebaseToken() { return firebaseToken; }

    public void setFirebaseToken(String firebaseToken) { this.firebaseToken = firebaseToken; }

    public String getDeviceType() { return deviceType; }

    public void setDeviceType(String deviceType) { this.deviceType = deviceType; }

    public String getAppVersion() { return appVersion; }

    public void setAppVersion(String appVersion) { this.appVersion = appVersion; }

    public String getDeviceName() { return deviceName; }

    public void setDeviceName(String deviceName) { this.deviceName = deviceName; }

    public boolean isActive() { return active; }

    public void setActive(boolean active) { this.active = active; }

    public LocalDateTime getLastUsedAt() { return lastUsedAt; }

    public void setLastUsedAt(LocalDateTime lastUsedAt) { this.lastUsedAt = lastUsedAt; }
}
