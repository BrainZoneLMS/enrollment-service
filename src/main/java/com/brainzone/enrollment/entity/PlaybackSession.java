package com.brainzone.enrollment.entity;

import lombok.*;
import org.springframework.data.annotation.Id;
import org.springframework.data.redis.core.RedisHash;
import org.springframework.data.redis.core.TimeToLive;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

@RedisHash("playback_sessions")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PlaybackSession implements Serializable {

    @Id
    private String id; // Định dạng key Redis: "stream:session:" + studentId

    private UUID sessionId;
    private UUID studentId;
    private UUID lessonId;
    private String deviceId;
    private Instant startedAt;

    @TimeToLive
    @Builder.Default
    private Long ttl = 30L; // TTL 30 giây per ADR-006
}