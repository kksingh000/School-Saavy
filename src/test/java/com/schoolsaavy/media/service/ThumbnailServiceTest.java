package com.schoolsaavy.media.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Pins thumbnail generation.
 *
 * <p>These run against real image bytes rather than mocks — the whole question is
 * whether the output is actually a correctly sized image, which a mock cannot
 * answer.
 */
class ThumbnailServiceTest {

    private ThumbnailService service;

    @BeforeEach
    void setUp() {
        service = new ThumbnailService();
    }

    /** A real encoded image of the given dimensions. */
    private static byte[] image(int width, int height, String format) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.BLUE);
        g.fillRect(0, 0, width, height);
        g.dispose();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ImageIO.write(image, format, out);
        return out.toByteArray();
    }

    private static BufferedImage decode(byte[] bytes) throws IOException {
        return ImageIO.read(new ByteArrayInputStream(bytes));
    }

    @Nested
    @DisplayName("Scaling")
    class Scaling {

        @Test
        @DisplayName("a landscape image is bounded by its width")
        void landscape() throws IOException {
            var result = service.generate(
                    new ByteArrayInputStream(image(1200, 800, "jpg")), "image/jpeg", "medium");

            assertThat(result).isPresent();
            BufferedImage out = decode(result.get().bytes());

            assertThat(out.getWidth()).isEqualTo(300);
            assertThat(out.getHeight())
                    .as("aspect ratio preserved: 800 * (300/1200) = 200")
                    .isEqualTo(200);
        }

        @Test
        @DisplayName("a portrait image is bounded by its height")
        void portrait() throws IOException {
            var result = service.generate(
                    new ByteArrayInputStream(image(600, 1200, "jpg")), "image/jpeg", "medium");

            BufferedImage out = decode(result.orElseThrow().bytes());

            assertThat(out.getHeight()).isEqualTo(300);
            assertThat(out.getWidth()).isEqualTo(150);
        }

        @Test
        @DisplayName("a square image comes out square")
        void square() throws IOException {
            var result = service.generate(
                    new ByteArrayInputStream(image(1000, 1000, "png")), "image/png", "small");

            BufferedImage out = decode(result.orElseThrow().bytes());

            assertThat(out.getWidth()).isEqualTo(150);
            assertThat(out.getHeight()).isEqualTo(150);
        }

        @Test
        @DisplayName("an image already smaller than the target is not upscaled")
        void noUpscaling() throws IOException {
            var result = service.generate(
                    new ByteArrayInputStream(image(100, 80, "jpg")), "image/jpeg", "large");

            BufferedImage out = decode(result.orElseThrow().bytes());

            // Upscaling produces a bigger file that looks worse.
            assertThat(out.getWidth()).isEqualTo(100);
            assertThat(out.getHeight()).isEqualTo(80);
        }

        @Test
        @DisplayName("an extreme aspect ratio never scales an edge below one pixel")
        void extremeRatio() throws IOException {
            var result = service.generate(
                    new ByteArrayInputStream(image(3000, 2, "jpg")), "image/jpeg", "small");

            BufferedImage out = decode(result.orElseThrow().bytes());

            assertThat(out.getWidth()).isEqualTo(150);
            assertThat(out.getHeight())
                    .as("rounds to 0 without the clamp, and a 0-height image cannot be created")
                    .isGreaterThanOrEqualTo(1);
        }
    }

    @Nested
    @DisplayName("Sizes")
    class Sizes {

        @Test
        @DisplayName("the three source sizes are 150/300/600")
        void sourceSizes() {
            assertThat(ThumbnailService.SIZES)
                    .containsEntry("small", 150)
                    .containsEntry("medium", 300)
                    .containsEntry("large", 600)
                    .hasSize(3);
        }

        @Test
        @DisplayName("generateAll produces all three from one decode")
        void allThree() throws IOException {
            var all = service.generateAll(image(2000, 1500, "jpg"), "image/jpeg");

            assertThat(all).hasSize(3);
            assertThat(decode(all.get("small").bytes()).getWidth()).isEqualTo(150);
            assertThat(decode(all.get("medium").bytes()).getWidth()).isEqualTo(300);
            assertThat(decode(all.get("large").bytes()).getWidth()).isEqualTo(600);
        }

        @Test
        @DisplayName("sizes come back smallest first")
        void ordering() throws IOException {
            var all = service.generateAll(image(2000, 1500, "jpg"), "image/jpeg");

            assertThat(all.keySet()).containsExactly("small", "medium", "large");
        }

        @Test
        @DisplayName("an unknown size name yields nothing")
        void unknownSize() throws IOException {
            assertThat(service.generate(
                    new ByteArrayInputStream(image(500, 500, "jpg")), "image/jpeg", "enormous"))
                    .isEmpty();
        }
    }

    @Nested
    @DisplayName("What can and cannot be thumbnailed")
    class Support {

        @Test
        @DisplayName("common image types are supported")
        void supported() {
            assertThat(service.canThumbnail("image/jpeg")).isTrue();
            assertThat(service.canThumbnail("image/png")).isTrue();
            assertThat(service.canThumbnail("image/gif")).isTrue();
        }

        @Test
        @DisplayName("HEIC is not — the JDK cannot decode it")
        void heicUnsupported() {
            // Accepted as an upload, but no thumbnail is produced and the client
            // falls back to the original. Better than a native decoder dependency.
            assertThat(service.canThumbnail("image/heic")).isFalse();
        }

        @Test
        @DisplayName("video is not thumbnailed")
        void videoUnsupported() {
            assertThat(service.canThumbnail("video/mp4")).isFalse();
        }

        @Test
        @DisplayName("a null content type is handled")
        void nullType() {
            assertThat(service.canThumbnail(null)).isFalse();
        }
    }

    @Nested
    @DisplayName("Failure is not fatal")
    class Failure {

        @Test
        @DisplayName("bytes that are not an image yield empty rather than throwing")
        void notAnImage() {
            var result = service.generate(
                    new ByteArrayInputStream("this is not a jpeg".getBytes(StandardCharsets.UTF_8)),
                    "image/jpeg", "medium");

            // The upload already succeeded; a corrupt image must not fail it.
            assertThat(result).isEmpty();
        }

        @Test
        @DisplayName("generateAll returns empty for undecodable bytes")
        void allFromGarbage() {
            assertThat(service.generateAll("garbage".getBytes(StandardCharsets.UTF_8),
                    "image/png")).isEmpty();
        }

        @Test
        @DisplayName("an unsupported type returns empty without reading the stream")
        void unsupportedType() throws IOException {
            assertThat(service.generateAll(image(100, 100, "jpg"), "video/mp4")).isEmpty();
        }
    }

    @Nested
    @DisplayName("Storage keys")
    class Keys {

        @Test
        @DisplayName("a thumbnail key sits beside its original")
        void besideOriginal() {
            assertThat(ThumbnailService.thumbnailKey("gallery/7/42/abc.jpg", "medium"))
                    .isEqualTo("gallery/7/42/abc_medium.jpg");
        }

        @Test
        @DisplayName("the output extension is jpg whatever the input was")
        void alwaysJpg() {
            assertThat(ThumbnailService.thumbnailKey("gallery/7/42/abc.png", "small"))
                    .isEqualTo("gallery/7/42/abc_small.jpg");
        }

        @Test
        @DisplayName("a key with no extension still works")
        void noExtension() {
            assertThat(ThumbnailService.thumbnailKey("gallery/7/42/abc", "large"))
                    .isEqualTo("gallery/7/42/abc_large.jpg");
        }

        @Test
        @DisplayName("only the final dot is treated as the extension")
        void dottedPath() {
            assertThat(ThumbnailService.thumbnailKey("gallery/7/42/my.holiday.photo.jpg", "small"))
                    .isEqualTo("gallery/7/42/my.holiday.photo_small.jpg");
        }
    }
}
