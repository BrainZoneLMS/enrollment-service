package com.brainzone.enrollment.dto.response;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import com.brainzone.enrollment.entity.Enrollment;
import com.brainzone.enrollment.enums.EnrollmentStatus;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EnrollmentResponse {
    private UUID enrollmentId;
    private UUID courseId;
    private EnrollmentStatus status;
    private Boolean isSequential;
    private BigDecimal progressPercent;
    private OffsetDateTime enrolledAt;

    public static EnrollmentResponse fromEntity(Enrollment entity) {
        return EnrollmentResponse.builder()
                .enrollmentId(entity.getId())
                .courseId(entity.getCourseId())
                .status(entity.getStatus())
                .isSequential(entity.getIsSequential())
                .progressPercent(entity.getProgressPercent())
                .enrolledAt(entity.getCreatedAt())
                .build();
    }
}