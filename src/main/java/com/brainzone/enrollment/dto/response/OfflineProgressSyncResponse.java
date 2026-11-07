package com.brainzone.enrollment.dto.response;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class OfflineProgressSyncResponse {
    private Integer syncedCount;
    private BigDecimal courseProgressPercent;
    private Boolean isCourseCompleted;
    private OffsetDateTime syncedAt;
}