package com.schoolsaavy.communication.repository;

import com.schoolsaavy.communication.domain.UserDeviceToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

/** {@code user_device_tokens}. */
public interface UserDeviceTokenRepository extends JpaRepository<UserDeviceToken, Long> {

    /** The unique key — re-registration updates this row rather than inserting. */
    Optional<UserDeviceToken> findByUserIdAndDeviceId(Long userId, String deviceId);

    List<UserDeviceToken> findByUserIdAndActiveTrue(Long userId);

    /**
     * Active tokens for many users at once — the send path's token lookup.
     *
     * <p>Batched deliberately: resolving tokens per recipient would be one query
     * per user, and a school-wide notification addresses hundreds.
     */
    @Query("""
           select t from UserDeviceToken t
           where t.user.id in :userIds and t.active = true
           order by t.user.id asc, t.id asc
           """)
    List<UserDeviceToken> findActiveForUsers(@Param("userIds") Collection<Long> userIds);

    /**
     * Deactivates a token by its Firebase value.
     *
     * <p>Called when Firebase reports a token as unregistered. Matches on the
     * token rather than the device, because that is all the failure response
     * carries — and the same token can in principle appear on more than one row
     * after a device restore, so this is not restricted to a single update.
     */
    @Modifying
    @Query("update UserDeviceToken t set t.active = false where t.firebaseToken = :token")
    int deactivateByFirebaseToken(@Param("token") String token);

    @Modifying
    @Query("""
           update UserDeviceToken t set t.active = false
           where t.user.id = :userId and t.deviceId = :deviceId
           """)
    int deactivate(@Param("userId") Long userId, @Param("deviceId") String deviceId);
}
