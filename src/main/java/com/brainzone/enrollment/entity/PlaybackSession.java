package com.brainzone.enrollment.entity;

import java.io.Serializable;
import java.time.Instant;
import java.util.UUID;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/**
* Model biểu diễn phiên phát video độc quyền (Single Active Stream).
* Lưu dạng JSON String thuần túy trong Redis key: stream:session:{studentId} per DES-SRV-04 §7.2.1.
*/
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PlaybackSession implements Serializable {
    private UUID sessionId;
    private UUID studentId;
    private UUID lessonId;
    private String deviceId;
    private Instant startedAt;
    private Instant lastHeartbeatAt;
}