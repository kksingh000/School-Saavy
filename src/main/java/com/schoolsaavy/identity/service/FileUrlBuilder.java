package com.schoolsaavy.identity.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Turns a stored relative file path into a public URL.
 *
 * <p>The Java equivalent of the {@code GeneratesFileUrls} trait, which several
 * API resources mix in to emit {@code *_url} fields alongside the raw path.
 *
 * <p>Lives in {@code identity.service} for now because {@code TeacherResource} is
 * the first consumer; it moves to the media package in Module 8, where the
 * upload/thumbnail pipeline is migrated.
 */
@Component
public class FileUrlBuilder {

    /** Thumbnail sizes hard-coded in the trait. */
    private static final Map<String, Integer> THUMBNAIL_SIZES = Map.of(
            "small", 150, "medium", 300, "large", 600);

    private final String mediaUrl;

    public FileUrlBuilder(@Value("${schoolsaavy.storage.public-url-base:}") String mediaUrl) {
        // rtrim($mediaUrl, '/')
        this.mediaUrl = mediaUrl == null ? "" : mediaUrl.replaceAll("/+$", "");
    }

    /**
     * {@code buildFileUrl()}.
     *
     * <p>Returns null for a null or empty path, passes absolute URLs through
     * untouched, and otherwise prefixes the configured media base.
     */
    public String buildFileUrl(String path) {
        if (path == null || path.isEmpty()) {
            return null;
        }
        if (isAbsoluteUrl(path)) {
            return path;
        }
        // ltrim($path, '/')
        return mediaUrl + "/" + path.replaceAll("^/+", "");
    }

    /**
     * {@code generateThumbnailUrls()} — derives the three thumbnail URLs from an
     * image path.
     *
     * <p>Returns an empty map when the path has no extension, matching the trait's
     * {@code str_contains($filePath, '.')} guard. Thumbnails are always
     * {@code .jpg} regardless of the source format, and live under
     * {@code {dir}/thumbnails/{size}/{filename}.jpg}.
     */
    public Map<String, String> buildThumbnailUrls(String filePath) {
        if (filePath == null || !filePath.contains(".")) {
            return Map.of();
        }

        int lastSlash = filePath.lastIndexOf('/');
        String directory = lastSlash >= 0 ? filePath.substring(0, lastSlash) : ".";
        String basename = lastSlash >= 0 ? filePath.substring(lastSlash + 1) : filePath;

        int lastDot = basename.lastIndexOf('.');
        String filename = lastDot >= 0 ? basename.substring(0, lastDot) : basename;

        // LinkedHashMap so small/medium/large keep a stable JSON order.
        Map<String, String> urls = new LinkedHashMap<>();
        for (String size : new String[]{"small", "medium", "large"}) {
            urls.put(size, buildFileUrl(directory + "/thumbnails/" + size + "/" + filename + ".jpg"));
        }
        return urls;
    }

    /** Pixel dimension for a named thumbnail size, used by the generator in Module 8. */
    public static Integer thumbnailDimension(String size) {
        return THUMBNAIL_SIZES.get(size);
    }

    /**
     * Approximates PHP's {@code filter_var($path, FILTER_VALIDATE_URL)}.
     *
     * <p>That filter accepts only absolute URLs with a scheme, so a bare path
     * such as {@code uploads/photo.jpg} correctly falls through to prefixing.
     */
    private static boolean isAbsoluteUrl(String path) {
        try {
            URI uri = new URI(path);
            return uri.isAbsolute() && uri.getScheme() != null;
        } catch (URISyntaxException e) {
            return false;
        }
    }
}
