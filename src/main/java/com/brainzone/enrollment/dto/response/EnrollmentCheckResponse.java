package com.brainzone.enrollment.dto.response;
import java.math.BigDecimal;
import java.time.Instant;

public record EnrollmentCheckResponse(
    Boolean isEnrolled,
    String enrollmentStatus,
    BigDecimal progressPercent,
    Boolean isUnlocked,
    String lockedReason,
    Instant enrolledAt
) {
    public static EnrollmentCheckResponse mockAllowed(){
        return new EnrollmentCheckResponse(
            true,
            "ACTIVE",
            new BigDecimal("100.00"),
            true,
            null,
            Instant.now()
        );
    }
}