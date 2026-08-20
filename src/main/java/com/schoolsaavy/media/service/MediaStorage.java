package com.schoolsaavy.media.service;

import com.schoolsaavy.media.domain.MediaType;

import java.io.InputStream;

/**
 * Where uploaded files live.
 *
 * <p>An interface rather than a concrete S3 client so the gallery service depends
 * on the operation, not the vendor. The source reaches for Laravel's
 * {@code Storage} facade directly, which works but makes the local-disk and S3
 * cases indistinguishable at the call site.
 *
 * <p>Implementations are responsible for producing a storage <b>key</b>, never a
 * URL. Keys are what get persisted; {@link #publicUrl} turns one into a URL at
 * serialisation time, so changing bucket or putting a CDN in front needs no data
 * migration.
 */
public interface MediaStorage {

    /**
     * A file that has been stored.
     *
     * @param path           the storage key, e.g. {@code gallery/7/42/abc.jpg}
     * @param originalName   the name the client uploaded it under, shown on download
     * @param mimeType       the detected content type — sniffed, not taken from the
     *                       client's header, which is attacker-controlled
     * @param sizeBytes      the stored size
     * @param mediaType      photo or video, derived from the content type
     * @param thumbnailPath  the generated thumbnail's key, or null when none was
     *                       produced
     */
    record StoredFile(
            String path,
            String originalName,
            String mimeType,
            long sizeBytes,
            MediaType mediaType,
            String thumbnailPath
    ) {}

    /**
     * Stores a file under a school and album.
     *
     * <p>Implementations must generate their own key rather than trusting the
     * supplied filename: a client-supplied name can contain path traversal, and two
     * uploads of {@code photo.jpg} must not collide.
     */
    StoredFile store(long schoolId, long albumId, String originalName,
                     String declaredMimeType, long sizeBytes, InputStream content);

    /**
     * Deletes a stored file, swallowing failures.
     *
     * <p>Used after the database rows are already gone, where a failure leaves an
     * orphaned file — recoverable — and throwing would fail a request whose real
     * work has already succeeded.
     */
    void deleteQuietly(String path);

    /** Turns a storage key into a URL a browser can fetch. */
    String publicUrl(String path);
}
