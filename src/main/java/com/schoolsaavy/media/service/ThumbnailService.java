package com.schoolsaavy.media.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.imageio.ImageIO;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Generates gallery thumbnails.
 *
 * <p>Ports {@code App\Services\ThumbnailService}, keeping its three sizes —
 * {@code small} 150px, {@code medium} 300px, {@code large} 600px — since the
 * gallery client requests them by name.
 *
 * <p>Uses {@code ImageIO} from the JDK rather than a library. The requirement is
 * "scale an image down and re-encode it", which the platform does; adding
 * ImageMagick or Thumbnailator would mean a native dependency or another jar for
 * about forty lines of work.
 *
 * <h2>Bounded, not stretched</h2>
 * The source's sizes are a single number per name, and it scales the <em>longest
 * edge</em> to it. A portrait photo and a landscape one both come out at most 300px
 * on their longest side, preserving aspect ratio. An image already smaller than the
 * target is left alone rather than upscaled into blur.
 *
 * <h2>Failure is not fatal</h2>
 * A thumbnail that cannot be generated returns empty. The upload has already
 * succeeded and the original is intact; the client falls back to it. A corrupt or
 * unusual image must not fail the upload that carried it.
 */
@Service
public class ThumbnailService {

    private static final Logger log = LoggerFactory.getLogger(ThumbnailService.class);

    /** The source's three sizes, longest-edge in pixels. */
    public static final Map<String, Integer> SIZES = Map.of(
            "small", 150,
            "medium", 300,
            "large", 600);

    /**
     * Formats {@code ImageIO} can decode without extra plugins.
     *
     * <p>HEIC is deliberately absent: the storage layer accepts it as an upload,
     * but the JDK cannot decode it, so a thumbnail is simply not produced and the
     * client uses the original. Better than pulling in a native decoder for a
     * format only some iPhones send.
     */
    private static final java.util.Set<String> DECODABLE = java.util.Set.of(
            "image/jpeg", "image/png", "image/gif", "image/webp");

    /** JPEG output — thumbnails are for display, not archival. */
    private static final String OUTPUT_FORMAT = "jpg";

    /** A generated thumbnail: its bytes, and the size name it satisfies. */
    public record Thumbnail(String sizeName, int longestEdge, byte[] bytes) {}

    /**
     * Whether this content type can be thumbnailed at all.
     *
     * <p>Video returns false — extracting a frame needs a media pipeline, which the
     * source does not do either.
     */
    public boolean canThumbnail(String mimeType) {
        return mimeType != null && DECODABLE.contains(mimeType.toLowerCase(Locale.ROOT));
    }

    /**
     * Generates one thumbnail at the named size.
     *
     * @return empty when the image cannot be decoded, the size name is unknown, or
     *         encoding fails — never an exception
     */
    public Optional<Thumbnail> generate(InputStream source, String mimeType, String sizeName) {
        Integer longestEdge = SIZES.get(sizeName);

        if (longestEdge == null) {
            log.warn("Unknown thumbnail size '{}'", sizeName);
            return Optional.empty();
        }
        if (!canThumbnail(mimeType)) {
            return Optional.empty();
        }

        try {
            BufferedImage original = ImageIO.read(source);
            if (original == null) {
                // ImageIO returns null rather than throwing for a file whose bytes
                // do not match its declared type.
                log.warn("Could not decode image declared as {}", mimeType);
                return Optional.empty();
            }

            BufferedImage scaled = scaleToFit(original, longestEdge);
            byte[] bytes = encode(scaled);

            return Optional.of(new Thumbnail(sizeName, longestEdge, bytes));

        } catch (IOException | RuntimeException e) {
            log.warn("Thumbnail generation failed for {}: {}", mimeType, e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Generates all three sizes from one read of the source.
     *
     * <p>The stream is consumed once and the decoded image reused — decoding a
     * 12-megapixel photo three times to produce three thumbnails would be the
     * obvious waste here.
     */
    public Map<String, Thumbnail> generateAll(InputStream source, String mimeType) {
        Map<String, Thumbnail> generated = new LinkedHashMap<>();

        if (!canThumbnail(mimeType)) {
            return generated;
        }

        BufferedImage original;
        try {
            original = ImageIO.read(source);
        } catch (IOException | RuntimeException e) {
            log.warn("Could not decode image declared as {}: {}", mimeType, e.getMessage());
            return generated;
        }

        if (original == null) {
            log.warn("Could not decode image declared as {}", mimeType);
            return generated;
        }

        // Smallest first, so the ordering matches the source's array.
        for (String sizeName : new String[]{"small", "medium", "large"}) {
            int longestEdge = SIZES.get(sizeName);
            try {
                byte[] bytes = encode(scaleToFit(original, longestEdge));
                generated.put(sizeName, new Thumbnail(sizeName, longestEdge, bytes));

            } catch (IOException | RuntimeException e) {
                log.warn("Failed to generate '{}' thumbnail: {}", sizeName, e.getMessage());
            }
        }
        return generated;
    }

    /**
     * Scales so the longest edge is at most {@code longestEdge}, preserving aspect
     * ratio.
     *
     * <p>An image already within bounds is returned unchanged — upscaling produces
     * a larger file that looks worse.
     */
    private static BufferedImage scaleToFit(BufferedImage original, int longestEdge) {
        int width = original.getWidth();
        int height = original.getHeight();

        if (width <= longestEdge && height <= longestEdge) {
            return original;
        }

        double scale = (double) longestEdge / Math.max(width, height);
        int targetWidth = Math.max(1, (int) Math.round(width * scale));
        int targetHeight = Math.max(1, (int) Math.round(height * scale));

        // TYPE_INT_RGB, not ARGB: the output is JPEG, which has no alpha channel.
        // Writing an ARGB image as JPEG produces colour-inverted output on some
        // encoders.
        BufferedImage scaled = new BufferedImage(targetWidth, targetHeight,
                BufferedImage.TYPE_INT_RGB);

        Graphics2D graphics = scaled.createGraphics();
        try {
            // A transparent PNG would otherwise composite onto black.
            graphics.setColor(java.awt.Color.WHITE);
            graphics.fillRect(0, 0, targetWidth, targetHeight);

            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING,
                    RenderingHints.VALUE_RENDER_QUALITY);
            graphics.setRenderingHint(RenderingHints.KEY_ANTIALIASING,
                    RenderingHints.VALUE_ANTIALIAS_ON);

            graphics.drawImage(original, 0, 0, targetWidth, targetHeight, null);

        } finally {
            graphics.dispose();
        }
        return scaled;
    }

    private static byte[] encode(BufferedImage image) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!ImageIO.write(image, OUTPUT_FORMAT, out)) {
            throw new IOException("No " + OUTPUT_FORMAT + " writer available");
        }
        return out.toByteArray();
    }

    /** Convenience for callers holding bytes rather than a stream. */
    public Map<String, Thumbnail> generateAll(byte[] source, String mimeType) {
        return generateAll(new ByteArrayInputStream(source), mimeType);
    }

    /**
     * The storage key a thumbnail is written under.
     *
     * <p>Derived from the original's key so the two stay together and a delete can
     * find both: {@code gallery/7/42/abc.jpg} → {@code gallery/7/42/abc_medium.jpg}.
     */
    public static String thumbnailKey(String originalKey, String sizeName) {
        int dot = originalKey.lastIndexOf('.');
        String stem = dot < 0 ? originalKey : originalKey.substring(0, dot);
        return stem + "_" + sizeName + "." + OUTPUT_FORMAT;
    }
}
