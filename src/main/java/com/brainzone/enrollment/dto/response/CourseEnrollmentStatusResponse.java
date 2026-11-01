package com.brainzone.enrollment.dto.response;

import java.math.BigDecimal;
import java.util.UUID;

import com.brainzone.enrollment.entity.Enrollment;
import com.brainzone.enrollment.enums.EnrollmentStatus;

import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CourseEnrollmentStatusResponse {
    private UUID courseId;
    private Boolean isEnrolled;
    private UUID enrollmentId;
    private EnrollmentStatus status;
    private BigDecimal progressPercent;

    // Trường hợp 1: Đã ghi danh -> Trích xuất dữ liệu từ Entity ra
    public static CourseEnrollmentStatusResponse fromEntity(Enrollment entity) {
        return CourseEnrollmentStatusResponse.builder()
                .courseId(entity.getCourseId())
                .isEnrolled(true)
                .enrollmentId(entity.getId())
                .status(entity.getStatus())
                .progressPercent(entity.getProgressPercent())
                .build();
    }

    // Trường hợp 2: Chưa ghi danh -> Báo false, các trường kia để null
    public static CourseEnrollmentStatusResponse notEnrolled(UUID courseId) {
        return CourseEnrollmentStatusResponse.builder()
                .courseId(courseId)
                .isEnrolled(false)
                .enrollmentId(null)
                .status(null)
                .progressPercent(null)
                .build();
    }
}