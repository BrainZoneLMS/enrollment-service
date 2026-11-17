package com.brainzone.enrollment.dto.response;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class HeartbeatResponse {
    private Boolean acknowledged;
    private Integer nextHeartbeatSeconds;
    private Boolean isCompleted;
}