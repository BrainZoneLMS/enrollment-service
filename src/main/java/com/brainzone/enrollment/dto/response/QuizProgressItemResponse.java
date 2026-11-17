package com.brainzone.enrollment.dto.response;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import com.brainzone.enrollment.entity.QuizProgress;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class QuizProgressItemResponse {
    private UUID quizId;
    private UUID chapterId;
    private Integer itemOrder;
    private Boolean passed;
    private BigDecimal bestScore;
    private Integer attemptCount;
    private Boolean isUnlocked;
    private OffsetDateTime completedAt;

    public static QuizProgressItemResponse fromEntity(QuizProgress entity, boolean isUnlocked) {
        return QuizProgressItemResponse.builder()
                .quizId(entity.getQuizId())
                .chapterId(entity.getChapterId())
                .itemOrder(entity.getItemOrder())
                .passed(entity.getPassed())
                .bestScore(entity.getBestScore())
                .attemptCount(entity.getAttemptCount())
                .isUnlocked(isUnlocked)
                .completedAt(entity.getCompletedAt())
                .build();
    }
}