package com.brainzone.enrollment.dto.internal;

import java.util.List;
import java.util.UUID;

public record CourseStructureResponse(
        UUID courseId,
        String title,
        String learningMode,
        Integer totalChapters,
        Integer totalLessons,
        Integer totalDurationSeconds,
        List<ChapterStructureResponse> chapters
) {
    public record ChapterStructureResponse(
            UUID chapterId,
            String title,
            Integer sortOrder,
            List<LessonStructureResponse> lessons
    ) {}

    public record LessonStructureResponse(
            UUID lessonId,
            String title,
            String lessonType,
            Integer sortOrder,
            Integer durationSeconds,
            Boolean isFreePreview
    ) {}
}
