package com.brainzone.enrollment.controller;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import javax.sql.DataSource;
import java.sql.Connection;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

@RestController
@RequestMapping("/api/v1/enrollments")
@RequiredArgsConstructor
@Slf4j
public class EnrollmentPingController {
    private final RedisTemplate<String, Object> redisTemplate;
    private final DataSource dataSource;

    @GetMapping("/ping")
    public ResponseEntity<Map<String, Object>> ping() {
        boolean redisOk = false;
        try {
            String pong = redisTemplate.getConnectionFactory().getConnection().ping();
            redisOk = "PONG".equalsIgnoreCase(pong);
        } catch (Exception e) {
            log.warn("Redis ping failed: {}", e.getMessage());
        }

        boolean dbOk = false;
        try (Connection conn = dataSource.getConnection()) {
            dbOk = conn.isValid(2);
        } catch (Exception e) {
            log.warn("Database ping failed: {}", e.getMessage());
        }

        Map<String, Object> response = new LinkedHashMap<>();
        response.put("status", (redisOk && dbOk) ? "UP" : "DEGRADED");
        response.put("service", "enrollment-service");
        response.put("port", 8083);
        response.put("database", dbOk ? "CONNECTED" : "DISCONNECTED");
        response.put("redis", redisOk ? "CONNECTED" : "DISCONNECTED");
        response.put("timestamp", Instant.now().toString());

        return ResponseEntity.ok(response);
    }
}