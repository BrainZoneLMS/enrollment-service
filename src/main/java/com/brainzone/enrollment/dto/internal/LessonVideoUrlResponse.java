package com.brainzone.enrollment.dto.internal;

import java.util.UUID;

public record LessonVideoUrlResponse(
        UUID lessonId,
        String videoUrl,
        String videoSourceType,
        Long expiresInSeconds,
        Integer durationSeconds
) {}
