package com.brainzone.enrollment.client;

import com.brainzone.enrollment.dto.internal.CourseMetadataResponse;
import com.brainzone.enrollment.dto.internal.CourseStructureResponse;
import com.brainzone.enrollment.dto.internal.LessonVideoUrlResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;

import java.util.UUID;

@FeignClient(name = "course-service", url = "${services.course.url}")
public interface CourseClient {

    @GetMapping("/internal/courses/{id}")
    CourseMetadataResponse getCourseMetadata(@PathVariable("id") UUID courseId);

    @GetMapping("/internal/courses/{id}/structure")
    CourseStructureResponse getCourseStructure(@PathVariable("id") UUID courseId);

    @GetMapping("/internal/lessons/{id}/video-url")
    LessonVideoUrlResponse getLessonVideoUrl(@PathVariable("id") UUID lessonId);
}
