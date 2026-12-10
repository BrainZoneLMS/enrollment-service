package com.brainzone.enrollment.service;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import lombok.extern.slf4j.Slf4j;

/**
 * Bộ đệm Redis Hash + Debounce 60s cho nhịp tim Heartbeat 10s (DES-SRV-04 §7.2.3):
 * - Key: `stream:progress:{studentId}:{lessonId}` (TTL 2 giờ).
 * - Chỉ flush xuống PostgreSQL mỗi 60 giây, khi chênh lệch >= 60s, khi đạt ngưỡng 90% / complete,
 *   hoặc khi Redis gián đoạn (Fail-Open flush trực tiếp xuống DB).
 */
@Service
@Slf4j
public class HeartbeatProgressBufferService {

    public static final long DEBOUNCE_SECONDS = 60L;
    public static final Duration BUFFER_TTL = Duration.ofHours(2);

    private static final String FIELD_CURRENT_POSITION = "currentPosition";
    private static final String FIELD_WATCHED_SECONDS = "watchedSeconds";
    private static final String FIELD_DURATION = "duration";
    private static final String FIELD_LAST_DB_FLUSH_POSITION = "lastDbFlushPosition";
    private static final String FIELD_LAST_DB_FLUSH_AT = "lastDbFlushAtEpochSec";

    private final StringRedisTemplate redisTemplate;

    @Autowired
    public HeartbeatProgressBufferService(ObjectProvider<StringRedisTemplate> redisTemplateProvider) {
        this.redisTemplate = redisTemplateProvider != null ? redisTemplateProvider.getIfAvailable() : null;
    }

    public HeartbeatProgressBufferService(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    public static String buildKey(UUID studentId, UUID lessonId) {
        return "stream:progress:" + studentId + ":" + lessonId;
    }

    public Optional<BufferedProgress> readBuffer(UUID studentId, UUID lessonId) {
        if (redisTemplate == null) {
            return Optional.empty();
        }
        try {
            Map<Object, Object> entries = redisTemplate.opsForHash().entries(buildKey(studentId, lessonId));
            if (entries == null || entries.isEmpty()) {
                return Optional.empty();
            }
            int currentPos = parseInt(entries.get(FIELD_CURRENT_POSITION), 0);
            int watched = parseInt(entries.get(FIELD_WATCHED_SECONDS), 0);
            int duration = parseInt(entries.get(FIELD_DURATION), 0);
            int lastFlushPos = parseInt(entries.get(FIELD_LAST_DB_FLUSH_POSITION), 0);
            long lastFlushAt = parseLong(entries.get(FIELD_LAST_DB_FLUSH_AT), 0L);
            return Optional.of(new BufferedProgress(currentPos, watched, duration, lastFlushPos, lastFlushAt));
        } catch (Exception ex) {
            log.warn("Redis buffer read failed for student={} lesson={} (Fail-Open): {}",
                    studentId, lessonId, ex.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Lưu nhịp tim vào Redis Hash và quyết định có cần flush xuống PostgreSQL hay không.
     *
     * @return true nếu cần flush xuống PostgreSQL ngay lập tức, false nếu đã đệm thành công (debounced).
     */
    public boolean bufferAndShouldFlushToDb(
            UUID studentId,
            UUID lessonId,
            int currentPosition,
            int watchedSeconds,
            int durationSeconds,
            boolean forceFlush,
            long nowEpochSec
    ) {
        if (redisTemplate == null) {
            return true;
        }
        String key = buildKey(studentId, lessonId);
        try {
            Map<Object, Object> existing = redisTemplate.opsForHash().entries(key);
            boolean hasExisting = existing != null && !existing.isEmpty();

            long lastFlushAt = hasExisting ? parseLong(existing.get(FIELD_LAST_DB_FLUSH_AT), nowEpochSec) : nowEpochSec;
            int lastFlushPos = hasExisting ? parseInt(existing.get(FIELD_LAST_DB_FLUSH_POSITION), 0) : 0;

            boolean debounceElapsed = hasExisting && (nowEpochSec - lastFlushAt >= DEBOUNCE_SECONDS);
            boolean deltaReached = Math.abs(watchedSeconds - lastFlushPos) >= DEBOUNCE_SECONDS;
            boolean shouldFlush = forceFlush || debounceElapsed || deltaReached;

            Map<String, String> updated = new HashMap<>();
            updated.put(FIELD_CURRENT_POSITION, String.valueOf(currentPosition));
            updated.put(FIELD_WATCHED_SECONDS, String.valueOf(watchedSeconds));
            updated.put(FIELD_DURATION, String.valueOf(durationSeconds));
            updated.put(FIELD_LAST_DB_FLUSH_POSITION, String.valueOf(shouldFlush ? watchedSeconds : lastFlushPos));
            updated.put(FIELD_LAST_DB_FLUSH_AT, String.valueOf(shouldFlush ? nowEpochSec : lastFlushAt));

            redisTemplate.opsForHash().putAll(key, updated);
            redisTemplate.expire(key, BUFFER_TTL);
            return shouldFlush;
        } catch (Exception ex) {
            log.warn("Redis buffer write failed for student={} lesson={} (Fail-Open -> flush to DB): {}",
                    studentId, lessonId, ex.getMessage());
            return true;
        }
    }

    public void clearBuffer(UUID studentId, UUID lessonId) {
        if (redisTemplate == null) {
            return;
        }
        try {
            redisTemplate.delete(buildKey(studentId, lessonId));
        } catch (Exception ex) {
            log.warn("Redis buffer clear failed for student={} lesson={}: {}",
                    studentId, lessonId, ex.getMessage());
        }
    }

    private int parseInt(Object value, int fallback) {
        if (value == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(value.toString());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private long parseLong(Object value, long fallback) {
        if (value == null) {
            return fallback;
        }
        try {
            return Long.parseLong(value.toString());
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    public record BufferedProgress(
            int currentPosition,
            int watchedSeconds,
            int durationSeconds,
            int lastDbFlushPosition,
            long lastDbFlushAtEpochSec
    ) {}
}
