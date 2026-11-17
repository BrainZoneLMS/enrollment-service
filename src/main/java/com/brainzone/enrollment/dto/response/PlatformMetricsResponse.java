package com.brainzone.enrollment.dto.response;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

@Getter 
@Setter 
@NoArgsConstructor 
@AllArgsConstructor 
@Builder
public class PlatformMetricsResponse {
    private Long totalEnrollments;
    private Long totalCompletions;
    private BigDecimal platformCompletionRatePercent;
    private OffsetDateTime measuredAt;
}
