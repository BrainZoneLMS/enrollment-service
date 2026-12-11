package com.brainzone.enrollment.dto.response;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import com.brainzone.enrollment.enums.CertificatePdfStatus;
import com.brainzone.enrollment.enums.EnrollmentStatus;
import com.fasterxml.jackson.annotation.JsonInclude;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class MyEnrollmentItemResponse {
    private UUID enrollmentId;
    private UUID courseId;
    private String courseTitle;
    private String instructorName;
    private Integer totalLessons;
    private Integer totalDurationSeconds;
    private EnrollmentStatus status;
    private BigDecimal progressPercent;
    private OffsetDateTime enrolledAt;
    private OffsetDateTime lastAccessedAt;
    private LastLessonInfo lastLesson;
    private UUID certificateUuid;
    private CertificateInfo certificate;

    @Getter
    @Builder
    public static class LastLessonInfo {
        private UUID lessonId;
        private Integer lastPositionSeconds;
        private Integer durationSeconds;
    }

    @Getter
    @Builder
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public static class CertificateInfo {
        private UUID certificateUuid;
        private String studentName;
        private String courseTitle;
        private OffsetDateTime issuedAt;
        private CertificatePdfStatus pdfStatus;
        private String downloadUrl;
    }
}