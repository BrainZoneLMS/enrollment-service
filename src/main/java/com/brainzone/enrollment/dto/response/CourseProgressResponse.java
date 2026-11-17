package com.brainzone.enrollment.dto.response;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import com.brainzone.enrollment.enums.EnrollmentStatus;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class CourseProgressResponse {
    private UUID enrollmentId;
    private UUID courseId;
    private EnrollmentStatus status;
    private Boolean isSequential;
    private BigDecimal progressPercent;
    private OffsetDateTime enrolledAt;
    private OffsetDateTime lastAccessedAt;
    private UUID lastAccessedLessonId;
    private List<LessonProgressItemResponse> lessons;
    private List<QuizProgressItemResponse> quizzes;
}