package com.schoolsaavy.common.web.cache;

import com.schoolsaavy.common.config.ApiCacheProperties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Set;

/**
 * Redis-backed store for cached API responses, with <strong>working</strong>
 * tag-based invalidation.
 *
 * <h2>Why this exists (D-007 / A7)</h2>
 * The source tries to invalidate with:
 * <pre>{@code Cache::forget("fee_structures_{$schoolId}_*");}</pre>
 * Laravel's {@code forget()} takes a literal key and has <b>no wildcard
 * support</b>, so every one of those calls is a no-op and cached data serves
 * stale for the full TTL after a write.
 *
 * <p>Here each cached entry is registered in a Redis <em>set</em> per tag. Evicting
 * a tag reads that set and deletes the keys it names — an O(n) operation over the
 * tag's own members rather than a {@code KEYS *} scan, which would block Redis.
 *
 * <p>Tags are scoped per school, so one tenant's write never evicts another's
 * cache.
 */
@Component
public class ApiCacheStore {

    private static final Logger log = LoggerFactory.getLogger(ApiCacheStore.class);

    /** Prefix for the per-tag index sets. */
    private static final String TAG_INDEX_PREFIX = "api_cache_tag:";

    /**
     * How long a tag index lives. Comfortably longer than any response TTL, so
     * the index never expires while entries it references are still live.
     */
    private static final Duration TAG_INDEX_TTL = Duration.ofHours(24);

    private final StringRedisTemplate redis;
    private final ApiCacheProperties properties;

    public ApiCacheStore(StringRedisTemplate redis, ApiCacheProperties properties) {
        this.redis = redis;
        this.properties = properties;
    }

    public boolean isEnabled() {
        return properties.enabled();
    }

    /** The cached JSON body, or null on a miss. */
    public String get(String key) {
        try {
            return redis.opsForValue().get(key);
        } catch (RuntimeException e) {
            // A cache outage must degrade to a miss, never to a failed request.
            log.warn("Cache read failed for {}: {}", key, e.getMessage());
            return null;
        }
    }

    /**
     * Stores a response body and indexes it under each tag.
     *
     * @param tags     invalidation tags, e.g. {@code students}
     * @param schoolId scopes the tags so tenants cannot evict each other
     */
    public void put(String key, String body, Duration ttl, String[] tags, Long schoolId) {
        try {
            redis.opsForValue().set(key, body, ttl);

            for (String tag : tags) {
                String indexKey = tagIndexKey(tag, schoolId);
                redis.opsForSet().add(indexKey, key);
                redis.expire(indexKey, TAG_INDEX_TTL);
            }
        } catch (RuntimeException e) {
            log.warn("Cache write failed for {}: {}", key, e.getMessage());
        }
    }

    /**
     * Evicts every entry carrying {@code tag} for one school.
     *
     * <p>This is what the source intended and failed to do.
     */
    public void evictTag(String tag, Long schoolId) {
        String indexKey = tagIndexKey(tag, schoolId);
        try {
            Set<String> keys = redis.opsForSet().members(indexKey);
            if (keys != null && !keys.isEmpty()) {
                redis.delete(keys);
                log.debug("Evicted {} cached entries for tag '{}' (school {})",
                        keys.size(), tag, schoolId);
            }
            redis.delete(indexKey);
        } catch (RuntimeException e) {
            log.warn("Cache eviction failed for tag {}: {}", tag, e.getMessage());
        }
    }

    /** Evicts several tags at once, e.g. after a write that touches two resources. */
    public void evictTags(String[] tags, Long schoolId) {
        for (String tag : tags) {
            evictTag(tag, schoolId);
        }
    }

    private static String tagIndexKey(String tag, Long schoolId) {
        return TAG_INDEX_PREFIX + tag + ":school_" + (schoolId == null ? "none" : schoolId);
    }
}
