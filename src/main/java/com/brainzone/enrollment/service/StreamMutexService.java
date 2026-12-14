package com.brainzone.enrollment.service;

import java.time.Duration;
import java.time.Instant;
import java.util.Collections;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Service;

import com.brainzone.enrollment.entity.PlaybackSession;
import com.brainzone.enrollment.exception.EnrollmentErrorCode;
import com.brainzone.enrollment.exception.EnrollmentException;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * Service quản trị phiên phát video độc quyền (TTL 30s, DES-SRV-04 §7.2).
 * Bọc Resilience4j CircuitBreaker (`redisMutexCircuitBreaker`) với chính sách Fail-Open
 * và tăng Micrometer counter `lms_redis_mutex_fallback_total` khi Redis gián đoạn.
 */
@Service
public class StreamMutexService {

    public static final String REDIS_MUTEX_CIRCUIT_BREAKER = "redisMutexCircuitBreaker";
    public static final String FALLBACK_METRIC_NAME = "lms_redis_mutex_fallback_total";

    private static final Logger log = LoggerFactory.getLogger(StreamMutexService.class);
    private static final Duration SESSION_TTL = Duration.ofSeconds(30);

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final Counter fallbackCounter;

    @Autowired
    public StreamMutexService(
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            ObjectProvider<MeterRegistry> meterRegistryProvider
    ) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        MeterRegistry registry = meterRegistryProvider != null ? meterRegistryProvider.getIfAvailable() : null;
        this.fallbackCounter = registry != null
                ? Counter.builder(FALLBACK_METRIC_NAME)
                        .description("Total number of Fail-Open fallbacks triggered by Redis Stream Mutex")
                        .register(registry)
                : null;
    }

    public StreamMutexService(
            StringRedisTemplate redisTemplate,
            ObjectMapper objectMapper,
            MeterRegistry meterRegistry
    ) {
        this.redisTemplate = redisTemplate;
        this.objectMapper = objectMapper;
        this.fallbackCounter = meterRegistry != null
                ? Counter.builder(FALLBACK_METRIC_NAME)
                        .description("Total number of Fail-Open fallbacks triggered by Redis Stream Mutex")
                        .register(meterRegistry)
                : null;
    }

    /**
     * Lua Script Heartbeat toàn diện:
     * - Trả về  1: Khớp sessionId & deviceId -> Cập nhật lastHeartbeatAt và gia hạn TTL 30s.
     * - Trả về  2: Key không tồn tại -> Tự động tái tạo phiên mới nguyên tử.
     * - Trả về -1: Bị chiếm quyền (sai sessionId hoặc sai deviceId).
     */
    private static final String UNIFIED_HEARTBEAT_LUA =
            "local session = redis.call('get', KEYS[1]) " +
            "if not session then " +
            "  redis.call('set', KEYS[1], ARGV[1], 'EX', ARGV[4]) " +
            "  return 2 " +
            "end " +
            "local data = cjson.decode(session) " +
            "if data['sessionId'] == ARGV[2] and data['deviceId'] == ARGV[3] then " +
            "  data['lastHeartbeatAt'] = ARGV[5] " +
            "  redis.call('set', KEYS[1], cjson.encode(data), 'EX', ARGV[4]) " +
            "  return 1 " +
            "else " +
            "  return -1 " +
            "end";

    /**
     * Lua Script giải phóng session nguyên tử (Atomic Compare-And-Delete):
     * Chỉ xóa key nếu cả sessionId và deviceId trong Redis đều khớp chính xác.
     */
    private static final String RELEASE_LOCK_LUA =
            "local session = redis.call('get', KEYS[1]) " +
            "if session then " +
            "  local data = cjson.decode(session) " +
            "  if data['sessionId'] == ARGV[1] and data['deviceId'] == ARGV[2] then " +
            "    return redis.call('del', KEYS[1]) " +
            "  end " +
            "end " +
            "return 0";

    private final RedisScript<Long> heartbeatScript = new DefaultRedisScript<>(UNIFIED_HEARTBEAT_LUA, Long.class);
    private final RedisScript<Long> releaseScript = new DefaultRedisScript<>(RELEASE_LOCK_LUA, Long.class);

    private String buildSessionKey(UUID studentId) {
        return "stream:session:" + studentId;
    }

    /**
     * 1. Khởi tạo hoặc Chiếm quyền phiên phát video (POST /playback-session)
     */
    @CircuitBreaker(name = REDIS_MUTEX_CIRCUIT_BREAKER, fallbackMethod = "acquireSessionFallback")
    public PlaybackSession acquireSession(UUID studentId, UUID lessonId, String deviceId) {
        Instant now = Instant.now();
        PlaybackSession session = PlaybackSession.builder()
                .sessionId(UUID.randomUUID())
                .studentId(studentId)
                .lessonId(lessonId)
                .deviceId(deviceId)
                .startedAt(now)
                .lastHeartbeatAt(now)
                .build();

        String key = buildSessionKey(studentId);
        String jsonPayload = serializeSession(session);

        redisTemplate.opsForValue().set(key, jsonPayload, SESSION_TTL);
        log.info("Acquired stream mutex [SessionId: {}] for student: {}, device: {}",
                session.getSessionId(), studentId, deviceId);

        return session;
    }

    public PlaybackSession acquireSessionFallback(UUID studentId, UUID lessonId, String deviceId, Throwable ex) {
        recordFailOpenFallback("acquireSession", studentId, ex);
        Instant now = Instant.now();
        return PlaybackSession.builder()
                .sessionId(UUID.randomUUID())
                .studentId(studentId)
                .lessonId(lessonId)
                .deviceId(deviceId)
                .startedAt(now)
                .lastHeartbeatAt(now)
                .build();
    }

    /**
     * 2. Xử lý nhịp tim định kỳ (POST /heartbeat 10s/lần)
     */
    @CircuitBreaker(name = REDIS_MUTEX_CIRCUIT_BREAKER, fallbackMethod = "processHeartbeatFallback")
    public void processHeartbeat(UUID studentId, UUID lessonId, String deviceId, UUID sessionId) {
        if (sessionId == null || deviceId == null) {
            throw new EnrollmentException(EnrollmentErrorCode.STREAM_TAKEN_OVER, "Thông tin sessionId hoặc deviceId không hợp lệ.");
        }

        String key = buildSessionKey(studentId);
        Instant now = Instant.now();
        String nowIso = now.toString();

        // Tạo sẵn payload nhất quán timestamp để khôi phục phiên nếu key hết hạn
        PlaybackSession newSession = PlaybackSession.builder()
                .sessionId(sessionId)
                .studentId(studentId)
                .lessonId(lessonId)
                .deviceId(deviceId)
                .startedAt(now)
                .lastHeartbeatAt(now)
                .build();
        String newSessionJson = serializeSession(newSession);

        Long result = redisTemplate.execute(
                heartbeatScript,
                Collections.singletonList(key),
                newSessionJson,                              // ARGV[1]
                sessionId.toString(),                        // ARGV[2]
                deviceId,                                    // ARGV[3]
                String.valueOf(SESSION_TTL.toSeconds()),      // ARGV[4]
                nowIso                                       // ARGV[5]
        );

        // Xử lý an toàn nếu Redis trả về null (tránh rủi ro không xác định)
        if (result == null) {
            recordFailOpenFallback("processHeartbeat(null)", studentId, null);
            return;
        }

        // 1: Gia hạn thành công
        if (result == 1L) {
            return;
        }

        // 2: Tự động khôi phục session nguyên tử thành công
        if (result == 2L) {
            log.info("Self-healed missing stream session atomically for student: {}, session: {}", studentId, sessionId);
            return;
        }

        // -1: Bị chiếm quyền trên thiết bị hoặc tab khác -> Ném HTTP 409
        if (result == -1L) {
            log.warn("Stream taken over for student: {}. Session: {}, Device: {}", studentId, sessionId, deviceId);
            throw new EnrollmentException(EnrollmentErrorCode.STREAM_TAKEN_OVER);
        }

        // Trường hợp mã kết quả ngoài dự kiến
        log.warn("Unexpected heartbeat result from Redis: {} for student: {}", result, studentId);
    }

    public void processHeartbeatFallback(UUID studentId, UUID lessonId, String deviceId, UUID sessionId, Throwable ex) {
        if (ex instanceof EnrollmentException ee) {
            throw ee;
        }
        recordFailOpenFallback("processHeartbeat", studentId, ex);
    }

    /**
     * 3. Giải phóng phiên phát an toàn (Atomic Compare-And-Delete qua Lua Script)
     */
    @CircuitBreaker(name = REDIS_MUTEX_CIRCUIT_BREAKER, fallbackMethod = "releaseSessionFallback")
    public void releaseSession(UUID studentId, UUID sessionId, String deviceId) {
        if (sessionId == null || deviceId == null) {
            return;
        }

        String key = buildSessionKey(studentId);
        Long result = redisTemplate.execute(
                releaseScript,
                Collections.singletonList(key),
                sessionId.toString(),
                deviceId
        );

        if (Long.valueOf(1L).equals(result)) {
            log.info("Successfully released stream mutex for student: {}, sessionId: {}", studentId, sessionId);
        } else {
            log.debug("No active matching session to release for student: {}, sessionId: {}", studentId, sessionId);
        }
    }

    public void releaseSessionFallback(UUID studentId, UUID sessionId, String deviceId, Throwable ex) {
        recordFailOpenFallback("releaseSession", studentId, ex);
    }

    private String serializeSession(PlaybackSession session) {
        try {
            return objectMapper.writeValueAsString(session);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize PlaybackSession", e);
        }
    }

    private void recordFailOpenFallback(String operation, UUID studentId, Throwable ex) {
        if (fallbackCounter != null) {
            fallbackCounter.increment();
        }
        log.warn("Redis Mutex Unavailable during {} for student: {}. Falling back to Fail-Open mode: {}",
                operation, studentId, ex != null ? ex.getMessage() : "indeterminate");
    }
}