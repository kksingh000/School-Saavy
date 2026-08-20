package com.schoolsaavy.common.storage;

import com.schoolsaavy.common.exception.ApiExceptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * Local-disk file storage — the equivalent of Laravel's
 * {@code Storage::disk('public')->store($dir, 'public')}.
 *
 * <p><strong>Scope:</strong> this is the minimum needed by the profile-photo
 * endpoints in Module 1. The S3 driver, image resizing and the thumbnail pipeline
 * arrive with Module 8; {@code schoolsaavy.storage.driver=s3} is not yet honoured
 * and will fall back to local disk.
 *
 * <p>Returned paths are relative ({@code profiles/<uuid>.jpg}), matching what the
 * source persists in {@code profile_photo}. Absolute URLs are built separately by
 * {@code FileUrlBuilder}, so the stored value stays portable across environments.
 */
@Service
public class FileStorageService {

    private static final Logger log = LoggerFactory.getLogger(FileStorageService.class);

    /**
     * Extensions accepted for images, matching the Laravel rule
     * {@code image|mimes:jpeg,png,jpg,gif}.
     */
    private static final Set<String> IMAGE_EXTENSIONS = Set.of("jpeg", "jpg", "png", "gif");

    /** {@code max:2048} in Laravel's validator is 2048 <em>kilobytes</em>. */
    public static final long MAX_IMAGE_BYTES = 2048L * 1024L;

    private final Path root;

    public FileStorageService(@Value("${schoolsaavy.storage.local-root:./storage/app}") String localRoot) {
        this.root = Paths.get(localRoot).toAbsolutePath().normalize();
    }

    /**
     * Stores an uploaded image under {@code directory/} and returns its relative path.
     *
     * @throws ApiExceptions.Validation if the file is empty, oversized, or not an
     *                                  accepted image type
     */
    public String storeImage(MultipartFile file, String directory, String fieldName) {
        validateImage(file, fieldName);

        String extension = extensionOf(file.getOriginalFilename());
        // Random name: the original filename is attacker-controlled and must never
        // reach the filesystem. Laravel's store() does the same.
        String filename = UUID.randomUUID() + "." + extension;
        String relativePath = directory + "/" + filename;

        try {
            Path target = resolveSafely(relativePath);
            Files.createDirectories(target.getParent());
            try (InputStream in = file.getInputStream()) {
                Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
            }
            return relativePath;
        } catch (IOException e) {
            throw new IllegalStateException("Could not store upload: " + relativePath, e);
        }
    }

    /** Deletes a stored file, ignoring an already-absent one. */
    public void delete(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) {
            return;
        }
        try {
            Files.deleteIfExists(resolveSafely(relativePath));
        } catch (IOException | ApiExceptions.ApiException e) {
            // Matches the source, which only deletes when Storage::exists() and
            // never fails the request over a stale path.
            log.warn("Could not delete stored file {}", relativePath, e);
        }
    }

    public boolean exists(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) {
            return false;
        }
        try {
            return Files.exists(resolveSafely(relativePath));
        } catch (ApiExceptions.ApiException e) {
            return false;
        }
    }

    private void validateImage(MultipartFile file, String fieldName) {
        if (file == null || file.isEmpty()) {
            throw ApiExceptions.Validation.of(fieldName,
                    "The " + fieldName.replace('_', ' ') + " field is required.");
        }
        if (file.getSize() > MAX_IMAGE_BYTES) {
            throw ApiExceptions.Validation.of(fieldName,
                    "The " + fieldName.replace('_', ' ') + " field must not be greater than 2048 kilobytes.");
        }
        if (!IMAGE_EXTENSIONS.contains(extensionOf(file.getOriginalFilename()))) {
            throw ApiExceptions.Validation.of(fieldName,
                    "The " + fieldName.replace('_', ' ')
                            + " field must be a file of type: jpeg, png, jpg, gif.");
        }
    }

    private static String extensionOf(String filename) {
        if (filename == null) {
            return "";
        }
        int dot = filename.lastIndexOf('.');
        return dot < 0 ? "" : filename.substring(dot + 1).toLowerCase(Locale.ROOT);
    }

    /**
     * Resolves a relative path inside the storage root, refusing anything that
     * escapes it.
     *
     * <p>Guards against {@code ../} traversal in a caller-supplied path. The source
     * has no equivalent check because Laravel's {@code Storage} facade confines
     * paths to the disk root itself.
     */
    private Path resolveSafely(String relativePath) {
        Path resolved = root.resolve(relativePath).normalize();
        if (!resolved.startsWith(root)) {
            throw new ApiExceptions.Forbidden("Invalid storage path.");
        }
        return resolved;
    }
}
