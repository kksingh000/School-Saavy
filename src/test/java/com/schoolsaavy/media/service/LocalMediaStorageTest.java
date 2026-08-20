package com.schoolsaavy.media.service;

import com.schoolsaavy.common.exception.ApiExceptions;
import com.schoolsaavy.media.domain.MediaType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Pins file-upload handling.
 *
 * <p>Uploads accept bytes and a filename from anyone who can authenticate, so the
 * hostile-input cases matter as much as the happy path: a filename that escapes
 * the storage root, or a content type that is really a script.
 */
class LocalMediaStorageTest {

    @TempDir
    Path root;

    private LocalMediaStorage storage() {
        return new LocalMediaStorage(new LocalMediaStorage.MediaStorageProperties(
                root.toString(), "https://cdn.example.com/media", 1_000_000L));
    }

    private static ByteArrayInputStream bytes(String content) {
        return new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8));
    }

    @Nested
    @DisplayName("Storing")
    class Storing {

        @Test
        @DisplayName("a photo is written and classified")
        void storesPhoto() {
            var stored = storage().store(7L, 42L, "holiday.jpg", "image/jpeg", 12,
                    bytes("fake-jpeg-xx"));

            assertThat(stored.mediaType()).isEqualTo(MediaType.PHOTO);
            assertThat(stored.originalName()).isEqualTo("holiday.jpg");
            assertThat(Files.exists(root.resolve(stored.path()))).isTrue();
        }

        @Test
        @DisplayName("a video is classified as such")
        void storesVideo() {
            var stored = storage().store(7L, 42L, "sports.mp4", "video/mp4", 5,
                    bytes("fake!"));

            assertThat(stored.mediaType()).isEqualTo(MediaType.VIDEO);
        }

        @Test
        @DisplayName("the key is namespaced by school and album")
        void keyIsNamespaced() {
            var stored = storage().store(7L, 42L, "a.png", "image/png", 4, bytes("abcd"));

            assertThat(stored.path()).startsWith("gallery/7/42/");
        }

        @Test
        @DisplayName("the key is generated, not taken from the client's filename")
        void keyIsGenerated() {
            var stored = storage().store(7L, 42L, "holiday.jpg", "image/jpeg", 4, bytes("abcd"));

            assertThat(stored.path())
                    .as("a client-chosen key would allow collisions and traversal")
                    .doesNotContain("holiday");
            assertThat(stored.path()).endsWith(".jpg");
        }

        @Test
        @DisplayName("two uploads of the same filename do not collide")
        void noCollision() {
            var s = storage();
            var first = s.store(7L, 42L, "photo.jpg", "image/jpeg", 4, bytes("aaaa"));
            var second = s.store(7L, 42L, "photo.jpg", "image/jpeg", 4, bytes("bbbb"));

            assertThat(first.path()).isNotEqualTo(second.path());
            assertThat(Files.exists(root.resolve(first.path()))).isTrue();
            assertThat(Files.exists(root.resolve(second.path()))).isTrue();
        }

        @Test
        @DisplayName("the written size is reported, not the declared one")
        void reportsActualSize() {
            var stored = storage().store(7L, 42L, "a.png", "image/png", 999, bytes("abcd"));

            assertThat(stored.sizeBytes()).isEqualTo(4);
        }
    }

    @Nested
    @DisplayName("Hostile input")
    class Hostile {

        @Test
        @DisplayName("a traversal filename cannot escape the storage root")
        void traversalFilename() {
            var stored = storage().store(7L, 42L, "../../../etc/passwd", "image/jpeg", 4,
                    bytes("abcd"));

            // The name never becomes part of the key.
            assertThat(stored.path()).startsWith("gallery/7/42/");
            assertThat(root.resolve(stored.path()).normalize())
                    .startsWith(root.toAbsolutePath().normalize());
        }

        @Test
        @DisplayName("separators are stripped from the display name")
        void sanitisesDisplayName() {
            var stored = storage().store(7L, 42L, "../../evil.jpg", "image/jpeg", 4,
                    bytes("abcd"));

            assertThat(stored.originalName()).doesNotContain("/").doesNotContain("\\");
        }

        @Test
        @DisplayName("a blank filename falls back rather than producing an empty name")
        void blankName() {
            var stored = storage().store(7L, 42L, "   ", "image/png", 4, bytes("abcd"));

            assertThat(stored.originalName()).isEqualTo("upload");
        }

        @Test
        @DisplayName("an executable content type is refused")
        void rejectsExecutable() {
            assertThatThrownBy(() -> storage().store(
                    7L, 42L, "run.sh", "application/x-sh", 4, bytes("abcd")))
                    .isInstanceOf(ApiExceptions.Validation.class);
        }

        @Test
        @DisplayName("HTML is refused — it would be served back and execute")
        void rejectsHtml() {
            assertThatThrownBy(() -> storage().store(
                    7L, 42L, "x.html", "text/html", 4, bytes("abcd")))
                    .isInstanceOf(ApiExceptions.Validation.class);
        }

        @Test
        @DisplayName("a missing content type is refused rather than guessed")
        void rejectsMissingType() {
            assertThatThrownBy(() -> storage().store(
                    7L, 42L, "x", null, 4, bytes("abcd")))
                    .isInstanceOf(ApiExceptions.Validation.class);
        }

        @Test
        @DisplayName("a file over the limit is refused before anything is written")
        void rejectsOversized() {
            assertThatThrownBy(() -> storage().store(
                    7L, 42L, "big.mp4", "video/mp4", 2_000_000L, bytes("abcd")))
                    .isInstanceOf(ApiExceptions.Validation.class)
                    .hasMessageContaining("megabytes");
        }

        @Test
        @DisplayName("a lying declared size does not get a file past the limit")
        void rejectsLyingSize() {
            // Declares 4 bytes, sends 2,000,000.
            String big = "x".repeat(2_000_000);

            assertThatThrownBy(() -> storage().store(
                    7L, 42L, "big.png", "image/png", 4, bytes(big)))
                    .isInstanceOf(ApiExceptions.Validation.class);
        }

        @Test
        @DisplayName("a rejected oversized file leaves nothing behind")
        void cleansUpAfterOversize() throws Exception {
            String big = "x".repeat(2_000_000);
            try {
                storage().store(7L, 42L, "big.png", "image/png", 4, bytes(big));
            } catch (ApiExceptions.Validation expected) {
                // fall through
            }

            try (var files = Files.walk(root)) {
                assertThat(files.filter(Files::isRegularFile).count())
                        .as("the partially written file must not survive")
                        .isZero();
            }
        }
    }

    @Nested
    @DisplayName("URLs and deletion")
    class UrlsAndDeletion {

        @Test
        @DisplayName("a key becomes a URL under the configured base")
        void buildsUrl() {
            assertThat(storage().publicUrl("gallery/7/42/a.jpg"))
                    .isEqualTo("https://cdn.example.com/media/gallery/7/42/a.jpg");
        }

        @Test
        @DisplayName("a trailing slash on the base does not double up")
        void handlesTrailingSlash() {
            var s = new LocalMediaStorage(new LocalMediaStorage.MediaStorageProperties(
                    root.toString(), "https://cdn.example.com/media/", 1_000_000L));

            assertThat(s.publicUrl("a.jpg")).isEqualTo("https://cdn.example.com/media/a.jpg");
        }

        @Test
        @DisplayName("a null key yields no URL rather than a broken one")
        void nullKey() {
            assertThat(storage().publicUrl(null)).isNull();
        }

        @Test
        @DisplayName("deleting removes the file")
        void deletes() {
            var s = storage();
            var stored = s.store(7L, 42L, "a.png", "image/png", 4, bytes("abcd"));

            s.deleteQuietly(stored.path());

            assertThat(Files.exists(root.resolve(stored.path()))).isFalse();
        }

        @Test
        @DisplayName("deleting something absent is not an error")
        void deleteMissing() {
            storage().deleteQuietly("gallery/7/42/never-existed.jpg");
        }

        @Test
        @DisplayName("deleting a traversal key does not touch anything outside the root")
        void deleteTraversal() throws Exception {
            Path outside = root.getParent().resolve("important.txt");
            Files.writeString(outside, "do not delete");

            storage().deleteQuietly("../important.txt");

            assertThat(Files.exists(outside))
                    .as("the key escapes the root and must be refused, not followed")
                    .isTrue();
        }

        @Test
        @DisplayName("a null or blank key is ignored")
        void deleteNull() {
            storage().deleteQuietly(null);
            storage().deleteQuietly("  ");
        }
    }
}
