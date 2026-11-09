package com.brainzone.enrollment.dto.response;

import java.math.BigDecimal;
import java.util.UUID;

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
public class CourseMetricsResponse {
    private UUID courseId;
    private Long totalEnrolled;
    private Long activeLearners;
    private Long completedCount;
    private BigDecimal completionRatePercent;
    private BigDecimal averageProgressPercent;
}
