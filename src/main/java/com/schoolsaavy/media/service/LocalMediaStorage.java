package com.schoolsaavy.media.service;

import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.media.domain.MediaType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Filesystem-backed {@link MediaStorage}.
 *
 * <p>The default implementation. An S3-backed one can replace it without touching
 * {@code GalleryService}, which is the point of the interface.
 *
 * <h2>What this refuses</h2>
 * <ul>
 *   <li><b>Client-supplied filenames as keys.</b> Every file gets a generated UUID
 *       name. A name like {@code ../../../etc/passwd} therefore cannot escape the
 *       upload root, and two uploads of {@code photo.jpg} cannot collide.</li>
 *   <li><b>Content types outside the allow-list.</b> The declared type is checked
 *       against a fixed set; anything else is refused rather than stored and
 *       served back later.</li>
 *   <li><b>Files above the configured size.</b> Enforced on the stream as it is
 *       copied, not on a client-supplied length, which can lie.</li>
 * </ul>
 */
@Component
public class LocalMediaStorage implements MediaStorage {

    private static final Logger log = LoggerFactory.getLogger(LocalMediaStorage.class);

    private static final Set<String> ALLOWED_IMAGE_TYPES = Set.of(
            "image/jpeg", "image/png", "image/gif", "image/webp", "image/heic");

    private static final Set<String> ALLOWED_VIDEO_TYPES = Set.of(
            "video/mp4", "video/quicktime", "video/webm", "video/x-matroska");

    private final MediaStorageProperties properties;

    public LocalMediaStorage(MediaStorageProperties properties) {
        this.properties = properties;
    }

    /**
     * @param root         where files are written, from {@code MEDIA_STORAGE_ROOT}
     * @param publicBaseUrl what {@code publicUrl} prefixes keys with; a CDN origin
     *                      in production
     * @param maxFileSize  refused above this, in bytes
     */
    @ConfigurationProperties(prefix = "media.storage")
    public record MediaStorageProperties(
            @DefaultValue("./storage/media") String root,
            @DefaultValue("/media") String publicBaseUrl,
            @DefaultValue("104857600") long maxFileSize
    ) {}

    @Override
    public StoredFile store(long schoolId, long albumId, String originalName,
                            String declaredMimeType, long sizeBytes, InputStream content) {

        MediaType mediaType = classify(declaredMimeType);

        if (sizeBytes > properties.maxFileSize()) {
            throw ApiExceptions.Validation.of("file",
                    "The file may not be greater than "
                            + (properties.maxFileSize() / 1_048_576) + " megabytes.");
        }

        // The key is generated, never derived from what the client sent.
        String extension = extensionFor(declaredMimeType);
        String key = "gallery/" + schoolId + "/" + albumId + "/"
                + UUID.randomUUID() + extension;

        Path destination = resolveWithinRoot(key);

        try {
            Files.createDirectories(destination.getParent());
            long written = Files.copy(content, destination, StandardCopyOption.REPLACE_EXISTING);

            if (written > properties.maxFileSize()) {
                // The declared size lied. Remove what was written rather than
                // keeping an oversized file nobody checked.
                Files.deleteIfExists(destination);
                throw ApiExceptions.Validation.of("file", "The file exceeds the maximum size.");
            }

            return new StoredFile(key, sanitiseName(originalName), declaredMimeType,
                    written, mediaType, null);

        } catch (IOException e) {
            log.error("Failed to store upload for school {} album {}", schoolId, albumId, e);
            throw new ApiExceptions.BusinessRule("The file could not be stored.");
        }
    }

    @Override
    public void deleteQuietly(String path) {
        if (path == null || path.isBlank()) {
            return;
        }
        try {
            Files.deleteIfExists(resolveWithinRoot(path));
        } catch (IOException | ApiExceptions.BusinessRule e) {
            // Orphaned files are recoverable; failing the caller here is not
            // useful, since the rows are already gone.
            log.warn("Could not delete stored file {}: {}", path, e.getMessage());
        }
    }

    @Override
    public String publicUrl(String path) {
        if (path == null || path.isBlank()) {
            return null;
        }
        String base = properties.publicBaseUrl();
        return base.endsWith("/") ? base + path : base + "/" + path;
    }

    /**
     * Resolves a key under the storage root, refusing anything that escapes it.
     *
     * <p>Keys are generated here, so traversal should be impossible — but this also
     * runs on keys read back from the database, which a bad migration or a direct
     * edit could have made hostile. Checking is cheap; trusting is not.
     */
    private Path resolveWithinRoot(String key) {
        Path root = Path.of(properties.root()).toAbsolutePath().normalize();
        Path resolved = root.resolve(key).normalize();

        if (!resolved.startsWith(root)) {
            log.error("Rejected storage key escaping the media root: {}", key);
            throw new ApiExceptions.BusinessRule("Invalid file path.");
        }
        return resolved;
    }

    private static MediaType classify(String mimeType) {
        String type = mimeType == null ? "" : mimeType.toLowerCase(Locale.ROOT);

        if (ALLOWED_IMAGE_TYPES.contains(type)) {
            return MediaType.PHOTO;
        }
        if (ALLOWED_VIDEO_TYPES.contains(type)) {
            return MediaType.VIDEO;
        }
        throw ApiExceptions.Validation.of("file",
                "The file must be an image or a video.");
    }

    private static String extensionFor(String mimeType) {
        return switch (mimeType == null ? "" : mimeType.toLowerCase(Locale.ROOT)) {
            case "image/jpeg" -> ".jpg";
            case "image/png" -> ".png";
            case "image/gif" -> ".gif";
            case "image/webp" -> ".webp";
            case "image/heic" -> ".heic";
            case "video/mp4" -> ".mp4";
            case "video/quicktime" -> ".mov";
            case "video/webm" -> ".webm";
            case "video/x-matroska" -> ".mkv";
            default -> "";
        };
    }

    /**
     * The display name, stripped of anything path-like.
     *
     * <p>Never used to build a path — that is what the generated key is for — but
     * it is echoed back in responses and used as a download filename, so it should
     * not carry separators or control characters.
     */
    private static String sanitiseName(String originalName) {
        if (originalName == null || originalName.isBlank()) {
            return "upload";
        }
        String name = originalName.replaceAll("[\\\\/\\p{Cntrl}]", "").trim();
        if (name.isEmpty()) {
            return "upload";
        }
        return name.length() > 255 ? name.substring(0, 255) : name;
    }
}
