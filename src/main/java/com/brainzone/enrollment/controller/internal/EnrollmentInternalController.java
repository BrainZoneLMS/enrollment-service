package com.brainzone.enrollment.controller.internal;

import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.brainzone.enrollment.dto.response.CourseMetricsResponse;
import com.brainzone.enrollment.dto.response.EnrollmentCheckResponse;
import com.brainzone.enrollment.dto.response.PlatformMetricsResponse;
import com.brainzone.enrollment.service.EnrollmentService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@RestController 
@RequestMapping("/internal/enrollments")
@RequiredArgsConstructor 
@Slf4j 
public class EnrollmentInternalController{
    private final EnrollmentService enrollmentService;

    /**
     * Endpoint nội bộ phục vụ OpenFeign call từ Assessment Service
     * và Community Service.
     */
    @GetMapping("/check")
    public ResponseEntity<EnrollmentCheckResponse> checkEnrollment(
        @RequestParam UUID studentId,
        @RequestParam UUID courseId,
        @RequestParam(required = false) UUID quizId
    ){
        log.info("Internal check request: studentId={}, courseId={}, quizId={}", studentId, courseId, quizId);
        EnrollmentCheckResponse response = enrollmentService.checkEnrollment(studentId, courseId, quizId);
        return ResponseEntity.ok(response);
    }

    /**
     * Endpoint: GET /internal/enrollments/metrics/course/{courseId}
     * Phục vụ Course Service/Giảng viên tổng hợp số liệu tiến độ của khóa học
     */
    @GetMapping("/metrics/course/{courseId}")
    public ResponseEntity<CourseMetricsResponse> getCourseMetrics(
            @PathVariable UUID courseId
    ) {
        log.info("Internal course metrics request for courseId: {}", courseId);
        CourseMetricsResponse response = enrollmentService.getCourseMetrics(courseId);
        return ResponseEntity.ok(response);
    }

    /**
     * Endpoint: GET /internal/enrollments/metrics/platform
     * Phục vụ Admin Dashboard lấy thống kê toàn hệ thống (Kèm Cache-Aside Redis TTL 60s)
     */
    @GetMapping("/metrics/platform")
    public ResponseEntity<PlatformMetricsResponse> getPlatformMetrics() {
        PlatformMetricsResponse response = enrollmentService.getPlatformMetrics();
        return ResponseEntity.ok(response);
    }
}