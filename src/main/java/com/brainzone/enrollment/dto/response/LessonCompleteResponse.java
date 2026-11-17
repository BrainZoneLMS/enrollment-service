package com.brainzone.enrollment.dto.response;

import java.math.BigDecimal;
import java.util.UUID;

import com.brainzone.enrollment.enums.LessonProgressStatus;
import com.fasterxml.jackson.annotation.JsonInclude;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class LessonCompleteResponse {
    private UUID lessonId;
    private LessonProgressStatus lessonStatus;
    private BigDecimal progressPercent; 
    private UUID nextUnlockedLessonId;
    private Boolean isCourseCompleted;
}