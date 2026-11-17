package com.brainzone.enrollment.dto.response;

import java.time.OffsetDateTime;
import java.util.UUID;

import com.brainzone.enrollment.entity.LessonProgress;
import com.brainzone.enrollment.enums.LessonProgressStatus;
import com.brainzone.enrollment.enums.LessonType;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class LessonProgressItemResponse {
    private UUID lessonId;
    private UUID chapterId;
    private LessonType lessonType;
    private Integer lessonOrder;
    private LessonProgressStatus status;
    private Integer lastPositionSeconds;
    private Integer durationSeconds;
    private Boolean isUnlocked;
    private OffsetDateTime completedAt;

    public static LessonProgressItemResponse fromEntity(LessonProgress entity, boolean isUnlocked) {
        return LessonProgressItemResponse.builder()
                .lessonId(entity.getLessonId())
                .chapterId(entity.getChapterId())
                .lessonType(entity.getLessonType())
                .lessonOrder(entity.getLessonOrder())
                .status(entity.getStatus())
                .lastPositionSeconds(entity.getLastPositionSeconds())
                .durationSeconds(entity.getDurationSeconds())
                .isUnlocked(isUnlocked)
                .completedAt(entity.getCompletedAt())
                .build();
    }
}