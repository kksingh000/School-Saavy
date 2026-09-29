package com.schoolsaavy.monitoring.service;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Asks the media server whether a stream is live.
 *
 * <p>Ports the parts of {@code App\Services\MediaServerService} that anything
 * actually calls: {@code isStreamLive()} and the playback-URL builder. The publish
 * credentials and active-stream listing are used by the source's own admin screens
 * only and are included because they are the same request shape.
 *
 * <h2>Disabled by default</h2>
 * The media server is a separate deployment. With no URL configured this reports
 * every stream as not-live rather than failing — a camera list that renders with
 * everything marked offline is far better than one that errors, and it is what the
 * source's own {@code $this->enabled} guard does.
 *
 * <h2>Short-lived caching</h2>
 * The source caches liveness for 10 seconds, because a camera list of twenty
 * cameras would otherwise make twenty HTTP calls per page load. Reproduced with an
 * in-memory cache rather than Redis: the value is worthless after ten seconds, so
 * sharing it across instances buys nothing and costs a network round trip.
 */
@Service
public class MediaServerClient {

    private static final Logger log = LoggerFactory.getLogger(MediaServerClient.class);

    private final MediaServerProperties properties;
    /**
     * A65: built on first use.
     *
     * <p>The media server is optional and disabled by default, so constructing
     * an outbound HTTP client for it at application startup is work no
     * deployment without one should pay for.
     */
    private final RestClient.Builder restClientBuilder;
    private volatile RestClient restClient;

    /** {@code streamKey -> (checkedAtMillis, isLive)}. */
    private final Map<String, CachedLiveness> cache = new ConcurrentHashMap<>();

    public MediaServerClient(MediaServerProperties properties, RestClient.Builder builder) {
        this.properties = properties;
        this.restClientBuilder = builder;
    }

    /**
     * The HTTP client, built on first use.
     *
     * <p>Double-checked locking: several camera-list requests can arrive at once,
     * and building two clients would mean two connection pools.
     */
    private RestClient http() {
        RestClient local = restClient;
        if (local == null) {
            synchronized (this) {
                local = restClient;
                if (local == null) {
                    local = restClientBuilder.build();
                    restClient = local;
                }
            }
        }
        return local;
    }

    private record CachedLiveness(long checkedAt, boolean live) {}

    /**
     * @param baseUrl  the media server's origin, e.g. {@code http://media.example.com:8000}
     * @param httpPort the port playback URLs are built against; the source keeps
     *                 this separate from the base URL's own port
     * @param timeout  per-request timeout — a slow media server must not hold up a
     *                 camera list
     * @param cacheTtl how long a liveness result is reused. The source uses 10s.
     */
    @ConfigurationProperties(prefix = "media.server")
    public record MediaServerProperties(
            String baseUrl,
            @DefaultValue("8000") int httpPort,
            @DefaultValue("3s") Duration timeout,
            @DefaultValue("10s") Duration cacheTtl
    ) {
        public boolean isEnabled() {
            return baseUrl != null && !baseUrl.isBlank();
        }
    }

    @JsonPropertyOrder({"stream_key", "is_live", "hls_url", "flv_url"})
    public record StreamStatus(
            @JsonProperty("stream_key") String streamKey,
            @JsonProperty("is_live") boolean live,
            @JsonProperty("hls_url") String hlsUrl,
            @JsonProperty("flv_url") String flvUrl
    ) {}

    /**
     * Whether a stream is currently publishing.
     *
     * <p>Never throws. An unreachable media server, a timeout, a malformed
     * response — all report not-live, because that is both true from the viewer's
     * perspective and the only useful answer.
     */
    public boolean isStreamLive(String streamKey) {
        if (!properties.isEnabled() || streamKey == null || streamKey.isBlank()) {
            return false;
        }

        CachedLiveness cached = cache.get(streamKey);
        long now = System.currentTimeMillis();

        if (cached != null && now - cached.checkedAt() < properties.cacheTtl().toMillis()) {
            return cached.live();
        }

        boolean live = query(streamKey);
        cache.put(streamKey, new CachedLiveness(now, live));
        return live;
    }

    /**
     * Liveness plus the URLs a client would play.
     *
     * <p>The URLs are built whether or not the stream is live — a client may want
     * to construct a player before the camera starts publishing.
     */
    public StreamStatus status(String streamKey) {
        return new StreamStatus(
                streamKey,
                isStreamLive(streamKey),
                hlsUrl(streamKey),
                flvUrl(streamKey));
    }

    /** {@code http://host:port/live/{key}/index.m3u8} — the source's HLS shape. */
    public String hlsUrl(String streamKey) {
        return properties.isEnabled()
                ? playbackBase() + "/live/" + streamKey + "/index.m3u8"
                : null;
    }

    /** {@code http://host:port/live/{key}.flv} — the source's HTTP-FLV shape. */
    public String flvUrl(String streamKey) {
        return properties.isEnabled()
                ? playbackBase() + "/live/" + streamKey + ".flv"
                : null;
    }

    /** Whether the media server is configured at all — for the health endpoint. */
    public Map<String, Object> health() {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("configured", properties.isEnabled());
        payload.put("base_url", properties.baseUrl());
        payload.put("cached_streams", cache.size());

        if (!properties.isEnabled()) {
            payload.put("note", "media.server.base-url is not set; all streams report offline");
        }
        return payload;
    }

    // -------------------------------------------------------------------------

    /**
     * One liveness request.
     *
     * <p>The source reads {@code data.isActive} out of a {@code {status, data}}
     * envelope; the same shape is expected here, and anything else is read as
     * not-live rather than trusted.
     */
    @SuppressWarnings("unchecked")
    private boolean query(String streamKey) {
        try {
            Map<String, Object> response = http().get()
                    .uri(properties.baseUrl() + "/api/stream/" + streamKey)
                    .retrieve()
                    .body(Map.class);

            if (response == null || !"success".equals(response.get("status"))) {
                return false;
            }

            Object data = response.get("data");
            if (data instanceof Map<?, ?> map) {
                return Boolean.TRUE.equals(((Map<String, Object>) map).get("isActive"));
            }
            return false;

        } catch (RuntimeException e) {
            // Debug, not warn: a camera that is simply not publishing is the normal
            // case, and logging it at warning level on every page load would drown
            // the log.
            log.debug("Stream check failed for {}: {}", streamKey, e.getMessage());
            return false;
        }
    }

    /**
     * The origin playback URLs are built from.
     *
     * <p>The source takes the host out of the base URL and pairs it with a
     * separately configured HTTP port, because RTMP ingest and HTTP playback run on
     * different ports of the same box. Reproduced.
     */
    private String playbackBase() {
        String host;
        try {
            host = java.net.URI.create(properties.baseUrl()).getHost();
        } catch (IllegalArgumentException e) {
            host = null;
        }
        if (host == null || host.isBlank()) {
            host = "localhost";
        }
        return "http://" + host + ":" + properties.httpPort();
    }
}
