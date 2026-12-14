package com.brainzone.enrollment.dto.response;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AdminEnrollmentMetricsResponse {
    private String range;
    private long totalEnrollments;
    private long totalCompletions;
    private BigDecimal platformCompletionRatePercent;
    private long newEnrollmentsInPeriod;
    private long activeLearnersInPeriod;
    private List<TimeSeriesPoint> timeSeries;
    private List<CourseStatItem> courseStats;
    private OffsetDateTime measuredAt;

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class TimeSeriesPoint {
        private String label;
        private long enrollments;
        private long activeUsers;
    }

    @Getter
    @Setter
    @NoArgsConstructor
    @AllArgsConstructor
    @Builder
    public static class CourseStatItem {
        private UUID courseId;
        private long totalEnrollments;
        private long completedCount;
        private BigDecimal completionRatePercent;
        private BigDecimal avgProgressPercent;
    }
}
