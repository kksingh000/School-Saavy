package com.schoolsaavy.identity.service;

import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.common.security.TenantResolver;
import com.schoolsaavy.common.storage.FileStorageService;
import com.schoolsaavy.identity.api.dto.UserResponse;
import com.schoolsaavy.identity.domain.User;
import com.schoolsaavy.identity.domain.UserType;
import com.schoolsaavy.identity.repository.ParentProfileRepository;
import com.schoolsaavy.identity.repository.SchoolAdminRepository;
import com.schoolsaavy.identity.repository.SchoolStatisticsQuery;
import com.schoolsaavy.identity.repository.SuperAdminRepository;
import com.schoolsaavy.identity.repository.TeacherRepository;
import com.schoolsaavy.identity.repository.UserRepository;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Profile read/update, password change and school statistics — the counterpart of
 * {@code App\Http\Controllers\ProfileController}, whose logic lives in the
 * controller in the source.
 *
 * <p>The per-role profile tables have no common supertype in the schema (they
 * share {@code phone} and {@code profile_photo} by convention only), so the
 * mutating methods dispatch on {@code user_type} exactly as the PHP {@code match}
 * expressions do.
 */
@Service
public class ProfileService {

    /** Directory the source stores profile photos in: {@code ->store('profiles', 'public')}. */
    private static final String PROFILE_PHOTO_DIR = "profiles";

    private final UserRepository userRepository;
    private final SuperAdminRepository superAdminRepository;
    private final SchoolAdminRepository schoolAdminRepository;
    private final TeacherRepository teacherRepository;
    private final ParentProfileRepository parentProfileRepository;
    private final SchoolStatisticsQuery statisticsQuery;
    private final TenantResolver tenantResolver;
    private final UserResponseAssembler userAssembler;
    private final FileUrlBuilder fileUrlBuilder;
    private final FileStorageService fileStorage;
    private final PasswordEncoder passwordEncoder;

    public ProfileService(UserRepository userRepository,
                          SuperAdminRepository superAdminRepository,
                          SchoolAdminRepository schoolAdminRepository,
                          TeacherRepository teacherRepository,
                          ParentProfileRepository parentProfileRepository,
                          SchoolStatisticsQuery statisticsQuery,
                          TenantResolver tenantResolver,
                          UserResponseAssembler userAssembler,
                          FileUrlBuilder fileUrlBuilder,
                          FileStorageService fileStorage,
                          PasswordEncoder passwordEncoder) {
        this.userRepository = userRepository;
        this.superAdminRepository = superAdminRepository;
        this.schoolAdminRepository = schoolAdminRepository;
        this.teacherRepository = teacherRepository;
        this.parentProfileRepository = parentProfileRepository;
        this.statisticsQuery = statisticsQuery;
        this.tenantResolver = tenantResolver;
        this.userAssembler = userAssembler;
        this.fileUrlBuilder = fileUrlBuilder;
        this.fileStorage = fileStorage;
        this.passwordEncoder = passwordEncoder;
    }

    /**
     * {@code GET /api/profile} — the user plus school statistics.
     *
     * <p>{@code statistics} is null for a user with no school (notably a super
     * admin), and the key is still present.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> show(Long userId, UserType userType) {
        User user = loadUser(userId);

        Map<String, Long> statistics = tenantResolver.resolveSchoolId(userId, userType)
                .map(statisticsQuery::forSchool)
                .orElse(null);

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("user", userAssembler.toResponse(user));
        payload.put("statistics", statistics);
        return payload;
    }

    /** {@code GET /api/profile/statistics} — 404 when the user has no school. */
    @Transactional(readOnly = true)
    public Map<String, Long> statistics(Long userId, UserType userType) {
        Long schoolId = tenantResolver.resolveSchoolId(userId, userType)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("School not found"));
        return statisticsQuery.forSchool(schoolId);
    }

    /**
     * {@code PUT /api/profile} — updates the user's name and the profile's phone
     * and photo.
     *
     * <p>All three fields are {@code sometimes} in the source, so a null argument
     * means "leave unchanged" rather than "set to null". Note that {@code phone} is
     * {@code sometimes|nullable}, so an explicit null <em>would</em> clear it — a
     * distinction this signature cannot express and which the source's
     * {@code isset()} check also collapses, since {@code isset(null)} is false.
     * Behaviour therefore matches: null never clears the phone.
     */
    @Transactional
    public UserResponse update(Long userId, UserType userType,
                               String name, String phone, MultipartFile photo) {
        User user = loadUser(userId);

        if (name != null) {
            user.setName(name);
            userRepository.save(user);
        }

        applyToProfile(userId, userType, phone, photo);

        return userAssembler.toResponse(loadUser(userId));
    }

    /**
     * {@code POST /api/profile/photo} — replaces the photo only.
     *
     * @return the stored relative path and its public URL
     */
    @Transactional
    public Map<String, String> uploadPhoto(Long userId, UserType userType, MultipartFile photo) {
        String storedPath = applyToProfile(userId, userType, null, photo);

        if (storedPath == null) {
            throw new ApiExceptions.ResourceNotFound("Profile not found");
        }

        Map<String, String> payload = new LinkedHashMap<>();
        payload.put("profile_photo", storedPath);
        payload.put("profile_photo_url", fileUrlBuilder.buildFileUrl(storedPath));
        return payload;
    }

    /**
     * {@code PUT /api/profile/password}.
     *
     * <p>A wrong current password yields <strong>401</strong>, not 403 or 422 —
     * an unusual choice, but the existing contract.
     *
     * <p>As with the reset flow, existing access tokens are deliberately
     * <em>not</em> revoked: the source leaves other sessions signed in.
     */
    @Transactional
    public void changePassword(Long userId, String currentPassword, String newPassword) {
        User user = loadUser(userId);

        if (!passwordEncoder.matches(currentPassword, user.getPassword())) {
            throw new ApiExceptions.Unauthenticated("Current password is incorrect");
        }

        user.setPassword(passwordEncoder.encode(newPassword));
        userRepository.save(user);
    }

    // -------------------------------------------------------------------------

    /**
     * Applies phone and photo changes to whichever profile table backs this role.
     *
     * @return the newly stored photo path, or null if no photo was supplied or the
     *         user has no profile row
     */
    private String applyToProfile(Long userId, UserType userType,
                                  String phone, MultipartFile photo) {
        return switch (userType) {
            case SUPER_ADMIN -> superAdminRepository.findByUserId(userId).map(profile -> {
                if (phone != null) {
                    profile.setPhone(phone);
                }
                String stored = replacePhoto(profile.getProfilePhoto(), photo);
                if (stored != null) {
                    profile.setProfilePhoto(stored);
                }
                superAdminRepository.save(profile);
                return stored;
            }).orElse(null);

            case SCHOOL_ADMIN -> schoolAdminRepository.findByUserId(userId).map(profile -> {
                if (phone != null) {
                    profile.setPhone(phone);
                }
                String stored = replacePhoto(profile.getProfilePhoto(), photo);
                if (stored != null) {
                    profile.setProfilePhoto(stored);
                }
                schoolAdminRepository.save(profile);
                return stored;
            }).orElse(null);

            case TEACHER -> teacherRepository.findByUserId(userId).map(profile -> {
                if (phone != null) {
                    profile.setPhone(phone);
                }
                String stored = replacePhoto(profile.getProfilePhoto(), photo);
                if (stored != null) {
                    profile.setProfilePhoto(stored);
                }
                teacherRepository.save(profile);
                return stored;
            }).orElse(null);

            case PARENT -> parentProfileRepository.findByUserId(userId).map(profile -> {
                if (phone != null) {
                    profile.setPhone(phone);
                }
                String stored = replacePhoto(profile.getProfilePhoto(), photo);
                if (stored != null) {
                    profile.setProfilePhoto(stored);
                }
                parentProfileRepository.save(profile);
                return stored;
            }).orElse(null);

            // Students have no user account, so this is unreachable (A13).
            case STUDENT -> null;
        };
    }

    /** Stores the new photo and removes the old one, as the source does. */
    private String replacePhoto(String existingPath, MultipartFile photo) {
        if (photo == null || photo.isEmpty()) {
            return null;
        }
        if (existingPath != null && fileStorage.exists(existingPath)) {
            fileStorage.delete(existingPath);
        }
        return fileStorage.storeImage(photo, PROFILE_PHOTO_DIR, "profile_photo");
    }

    private User loadUser(Long userId) {
        return userRepository.findByIdWithProfiles(userId)
                .orElseThrow(() -> new ApiExceptions.ResourceNotFound("App\\Models\\User", userId));
    }
}
