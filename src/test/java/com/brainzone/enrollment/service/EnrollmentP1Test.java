package com.brainzone.enrollment.service;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;

import com.brainzone.enrollment.client.CourseClient;
import com.brainzone.enrollment.client.CourseGuardClient;
import com.brainzone.enrollment.entity.PlaybackSession;
import com.brainzone.enrollment.exception.EnrollmentErrorCode;
import com.brainzone.enrollment.exception.EnrollmentException;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EnrollmentP1Test {

    @Mock
    private CourseClient courseClient;
    @Mock
    private HashOperations<String, Object, Object> hashOperations;

    static class StubStringRedisTemplate extends StringRedisTemplate {
        private final HashOperations<String, Object, Object> hashOps;

        StubStringRedisTemplate(HashOperations<String, Object, Object> hashOps) {
            this.hashOps = hashOps;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <HK, HV> HashOperations<String, HK, HV> opsForHash() {
            return (HashOperations<String, HK, HV>) hashOps;
        }

        @Override
        public Boolean expire(String key, Duration timeout) {
            return Boolean.TRUE;
        }
    }

    @Test
    @DisplayName("P1-6a: CourseGuardClient áp dụng Fail-Closed trả 503 COURSE_SERVICE_UNAVAILABLE khi CircuitBreaker OPEN hoặc timeout")
    void courseGuardClient_FailClosedReturns503() {
        CourseGuardClient guard = new CourseGuardClient(courseClient);
        UUID courseId = UUID.randomUUID();
        UUID lessonId = UUID.randomUUID();

        CircuitBreaker cb = CircuitBreaker.ofDefaults(CourseGuardClient.CIRCUIT_BREAKER_NAME);
        CallNotPermittedException openEx = CallNotPermittedException.createCallNotPermittedException(cb);

        assertThatThrownBy(() -> guard.getCourseStructureFallback(courseId, openEx))
                .isInstanceOf(EnrollmentException.class)
                .satisfies(ex -> {
                    EnrollmentException ee = (EnrollmentException) ex;
                    assertThat(ee.getErrorCode()).isEqualTo(EnrollmentErrorCode.COURSE_SERVICE_UNAVAILABLE.name());
                    assertThat(ee.getHttpStatus().value()).isEqualTo(503);
                });

        assertThatThrownBy(() -> guard.getLessonVideoUrlFallback(lessonId, new RuntimeException("Read timed out")))
                .isInstanceOf(EnrollmentException.class)
                .satisfies(ex -> {
                    EnrollmentException ee = (EnrollmentException) ex;
                    assertThat(ee.getErrorCode()).isEqualTo(EnrollmentErrorCode.COURSE_SERVICE_UNAVAILABLE.name());
                    assertThat(ee.getHttpStatus().value()).isEqualTo(503);
                });
    }

    @Test
    @DisplayName("P1-6b: StreamMutexService Fail-Open khi Redis lỗi và tăng Micrometer counter lms_redis_mutex_fallback_total")
    void streamMutexService_FailOpenIncrementsMicrometerCounter() {
        SimpleMeterRegistry meterRegistry = new SimpleMeterRegistry();
        StreamMutexService mutexService = new StreamMutexService(null, new ObjectMapper(), meterRegistry);

        UUID studentId = UUID.randomUUID();
        UUID lessonId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();

        PlaybackSession session = mutexService.acquireSessionFallback(
                studentId, lessonId, "web-1", new RedisConnectionFailureException("Redis down"));
        assertThat(session.getSessionId()).isNotNull();

        mutexService.processHeartbeatFallback(
                studentId, lessonId, "web-1", sessionId, new RedisConnectionFailureException("Redis down"));

        double count = meterRegistry.counter(StreamMutexService.FALLBACK_METRIC_NAME).count();
        assertThat(count).isEqualTo(2.0);

        // Business 409 STREAM_TAKEN_OVER không bị nuốt bởi Fail-Open
        assertThatThrownBy(() -> mutexService.processHeartbeatFallback(
                studentId, lessonId, "web-1", sessionId, new EnrollmentException(EnrollmentErrorCode.STREAM_TAKEN_OVER)))
                .isInstanceOf(EnrollmentException.class)
                .satisfies(ex -> assertThat(((EnrollmentException) ex).getErrorCode())
                        .isEqualTo(EnrollmentErrorCode.STREAM_TAKEN_OVER.name()));
    }

    @Test
    @DisplayName("P1-7: HeartbeatProgressBufferService đệm Redis Hash 60s (không flush DB mỗi 10s), chỉ flush khi đủ 60s hoặc đạt 90%")
    void heartbeatBuffer_Debounces60sAndFlushesOnThresholdOrElapsed() {
        UUID studentId = UUID.randomUUID();
        UUID lessonId = UUID.randomUUID();
        String key = HeartbeatProgressBufferService.buildKey(studentId, lessonId);

        Map<Object, Object> store = new HashMap<>();
        when(hashOperations.entries(eq(key))).thenAnswer(inv -> new HashMap<>(store));
        doAnswer(inv -> {
            Map<?, ?> map = inv.getArgument(1);
            store.putAll(map);
            return null;
        }).when(hashOperations).putAll(eq(key), anyMap());

        HeartbeatProgressBufferService bufferService =
                new HeartbeatProgressBufferService(new StubStringRedisTemplate(hashOperations));

        long t0 = 1_700_000_000L;
        // t = 0s, pos = 10s -> đệm vào Redis, KHÔNG flush xuống DB
        assertThat(bufferService.bufferAndShouldFlushToDb(studentId, lessonId, 10, 10, 600, false, t0))
                .isFalse();
        // t = 30s, pos = 40s -> vẫn trong cửa sổ 60s -> KHÔNG flush DB
        assertThat(bufferService.bufferAndShouldFlushToDb(studentId, lessonId, 40, 40, 600, false, t0 + 30))
                .isFalse();
        // t = 60s, pos = 70s -> đủ 60s debounce -> FLUSH xuống PostgreSQL!
        assertThat(bufferService.bufferAndShouldFlushToDb(studentId, lessonId, 70, 70, 600, false, t0 + 60))
                .isTrue();
        // t = 70s nhưng forceFlush = true (đạt 90% hoàn thành) -> FLUSH ngay lập tức!
        assertThat(bufferService.bufferAndShouldFlushToDb(studentId, lessonId, 540, 540, 600, true, t0 + 70))
                .isTrue();
    }
}
