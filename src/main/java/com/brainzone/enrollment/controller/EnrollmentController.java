package com.brainzone.enrollment.controller;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import com.brainzone.enrollment.dto.response.ApiResponse;
import com.brainzone.enrollment.dto.response.EnrollmentResponse;
import com.brainzone.enrollment.service.EnrollmentService;
import com.brainzone.enrollment.service.EnrollmentService.EnrollmentResult;
import com.brainzone.enrollment.dto.response.CourseEnrollmentStatusResponse;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@RestController
@RequestMapping("/api/v1/courses")
@RequiredArgsConstructor
@Slf4j
public class EnrollmentController {
    private final EnrollmentService enrollmentService;
    
    // UUID giả lập dùng tạm khi bạn test ở Postman mà chưa có Gateway gửi Header xuống
    private static final UUID DEFAULT_LOCAL_STUDENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    /**
     * Endpoint: POST /api/v1/courses/{courseId}/enroll
    **/
    @PostMapping("/{courseId}/enroll")
    public ResponseEntity<ApiResponse<EnrollmentResponse>> enrollCourse(
        @PathVariable UUID courseId,
        @RequestHeader(value = "X-User-Id", required = false) String userIdHeader
    ) {
        // Ưu tiên lấy studentId từ Header do Gateway gửi, nếu null (local dev) thì lấy ID mặc định
        UUID studentId;
        if (userIdHeader != null && !userIdHeader.isBlank()) {
            studentId = UUID.fromString(userIdHeader);
        } else {
            studentId = DEFAULT_LOCAL_STUDENT_ID;
            log.warn("X-User-Id header missing (Local Dev mode) -> Using mock studentId: {}", studentId);
        }

        EnrollmentResult result = enrollmentService.enrollCourse(studentId, courseId);
        
        // Chuẩn spec: HTTP 201 nếu tạo mới, HTTP 200 nếu đã ghi danh trước đó (Idempotent)
        HttpStatus status = result.isNewlyCreated() ? HttpStatus.CREATED : HttpStatus.OK;

        return ResponseEntity.status(status).body(ApiResponse.ok(result.data()));
    }
    
    @GetMapping("/{courseId}/enrollment-status")
    public ResponseEntity<ApiResponse<CourseEnrollmentStatusResponse>> getEnrollmentStatus(
            @PathVariable UUID courseId,
            @RequestHeader(value = "X-User-Id", required = false) String userIdHeader
    ) {
        UUID studentId = (userIdHeader != null && !userIdHeader.isBlank())
                ? UUID.fromString(userIdHeader)
                : DEFAULT_LOCAL_STUDENT_ID;

        CourseEnrollmentStatusResponse response = enrollmentService.getEnrollmentStatus(studentId, courseId);
        return ResponseEntity.ok(ApiResponse.ok(response));
    }
}