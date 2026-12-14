package com.brainzone.enrollment.dto.internal;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.UUID;

@JsonIgnoreProperties(ignoreUnknown = true)
public record CourseMetadataResponse(
        UUID courseId,
        UUID instructorId,
        String title,
        Integer totalLessons,
        Integer totalDurationSeconds
) {}
