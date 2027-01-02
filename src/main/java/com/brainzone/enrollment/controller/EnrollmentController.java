package com.brainzone.enrollment.controller;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import com.brainzone.enrollment.dto.response.AdminEnrollmentMetricsResponse;
import com.brainzone.enrollment.dto.response.ApiResponse;
import com.brainzone.enrollment.dto.response.EnrollmentResponse;
import com.brainzone.enrollment.exception.EnrollmentErrorCode;
import com.brainzone.enrollment.exception.EnrollmentException;
import com.brainzone.enrollment.service.EnrollmentService;
import com.brainzone.enrollment.service.EnrollmentService.EnrollmentResult;
import com.brainzone.enrollment.dto.response.CourseEnrollmentStatusResponse;
import com.brainzone.enrollment.dto.response.CourseProgressResponse;
import com.brainzone.enrollment.dto.response.PlaybackSessionResponse;
import com.brainzone.enrollment.dto.request.HeartbeatRequest;
import com.brainzone.enrollment.dto.response.HeartbeatResponse;
import com.brainzone.enrollment.dto.response.LessonCompleteResponse;
import com.brainzone.enrollment.dto.request.OfflineProgressSyncRequest;
import com.brainzone.enrollment.dto.response.OfflineProgressSyncResponse;
import com.lms.common.context.UserContextHolder;
import com.lms.common.enums.ErrorCode;
import com.lms.common.exception.UnauthorizedException;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
@Slf4j
public class EnrollmentController {
    private final EnrollmentService enrollmentService;

    /**
     * Endpoint: GET /api/v1/enrollments/admin/metrics
     * Thống kê lượt ghi danh, tỷ lệ hoàn thành và chuỗi thời gian thực tế cho Admin Dashboard
     */
    @GetMapping("/enrollments/admin/metrics")
    public ResponseEntity<ApiResponse<AdminEnrollmentMetricsResponse>> getAdminDashboardMetrics(
            @RequestParam(defaultValue = "7d") String range,
            @RequestHeader(value = "X-User-Roles", required = false) String rolesHeader
    ) {
        boolean isAdmin = UserContextHolder.hasRole("ADMIN")
                || (rolesHeader != null && (rolesHeader.contains("ROLE_ADMIN") || rolesHeader.contains("ADMIN")));
        if (!isAdmin) {
            throw new EnrollmentException(EnrollmentErrorCode.FORBIDDEN_OPERATION, "Yêu cầu quyền ROLE_ADMIN để xem thống kê toàn sàn.");
        }
        AdminEnrollmentMetricsResponse response = enrollmentService.getAdminDashboardMetrics(range);
        return ResponseEntity.ok(ApiResponse.ok(response));
    }

    /**
     * Endpoint: POST /api/v1/courses/{courseId}/enroll
     * Chỉ tài khoản Học viên (ROLE_STUDENT) mới được phép ghi danh khóa học.
    **/
    @PostMapping("/courses/{courseId}/enroll")
    public ResponseEntity<ApiResponse<EnrollmentResponse>> enrollCourse(
        @PathVariable UUID courseId,
        @RequestHeader(value = "X-User-Roles", required = false) String rolesHeader
    ) {
        UUID studentId = requireCurrentUserId();
        if (!hasStudentRole(rolesHeader)) {
            throw new EnrollmentException(
                    EnrollmentErrorCode.FORBIDDEN_OPERATION,
                    "Chỉ tài khoản Học viên (ROLE_STUDENT) mới được phép ghi danh khóa học."
            );
        }
        EnrollmentResult result = enrollmentService.enrollCourse(studentId, courseId);
        
        // Chuẩn spec: HTTP 201 nếu tạo mới, HTTP 200 nếu đã ghi danh trước đó (Idempotent)
        HttpStatus status = result.isNewlyCreated() ? HttpStatus.CREATED : HttpStatus.OK;

        return ResponseEntity.status(status).body(ApiResponse.ok(result.data()));
    }

    private boolean hasStudentRole(String rolesHeader) {
        if (UserContextHolder.hasRole("STUDENT")) {
            return true;
        }
        if (rolesHeader == null || rolesHeader.isBlank()) {
            return false;
        }
        for (String token : rolesHeader.split(",")) {
            String trimmed = token.trim();
            if ("ROLE_STUDENT".equalsIgnoreCase(trimmed) || "STUDENT".equalsIgnoreCase(trimmed)) {
                return true;
            }
        }
        return false;
    }
    
    @GetMapping("/courses/{courseId}/enrollment-status")
    public ResponseEntity<ApiResponse<CourseEnrollmentStatusResponse>> getEnrollmentStatus(
            @PathVariable UUID courseId
    ) {
        UUID studentId = UserContextHolder.getUserIdAsUuid();
        CourseEnrollmentStatusResponse response = enrollmentService.getEnrollmentStatus(studentId, courseId);
        return ResponseEntity.ok(ApiResponse.ok(response));
    }

    /**
     * Endpoint: GET /api/v1/courses/{courseId}/progress
     * Lấy toàn bộ cây tiến độ bài học & quiz kèm trạng thái mở khóa tuần tự
     */
    @GetMapping("/courses/{courseId}/progress")
    public ResponseEntity<ApiResponse<CourseProgressResponse>> getCourseProgress(
            @PathVariable UUID courseId
    ){
        UUID studentId = requireCurrentUserId();

        CourseProgressResponse response = enrollmentService.getCourseProgress(studentId, courseId);
        return ResponseEntity.ok(ApiResponse.ok(response));
    }

    /**
     * Endpoint: POST /api/v1/lessons/{lessonId}/playback-session
     * Khởi tạo phiên phát video, chiếm khóa Redis Mutex chống xem đồng thời
     */
    @PostMapping("/lessons/{lessonId}/playback-session")
    public ResponseEntity<ApiResponse<PlaybackSessionResponse>> createPlaybackSession(
            @PathVariable UUID lessonId,
            @RequestBody @jakarta.validation.Valid com.brainzone.enrollment.dto.request.PlaybackSessionRequest request
    ) {
        UUID studentId = requireCurrentUserId();

        PlaybackSessionResponse response = enrollmentService.createPlaybackSession(
                studentId,
                lessonId,
                request.getDeviceId()
        );
        return ResponseEntity.ok(ApiResponse.ok(response));
    }

    /**
     * Endpoint: POST /api/v1/lessons/{lessonId}/heartbeat
     * Duy trì nhịp tim phiên phát độc quyền & đồng bộ mốc xem video
     */
    @PostMapping("/lessons/{lessonId}/heartbeat")
    public ResponseEntity<ApiResponse<HeartbeatResponse>> processHeartbeat(
            @PathVariable UUID lessonId,
            @RequestBody @jakarta.validation.Valid HeartbeatRequest request
    ) {
        UUID studentId = requireCurrentUserId();

        HeartbeatResponse response = enrollmentService.processHeartbeat(studentId, lessonId, request);
        return ResponseEntity.ok(ApiResponse.ok(response));
    }

    /**
     * Endpoint: POST /api/v1/lessons/{lessonId}/complete
     * Đánh dấu hoàn thành bài học (Reading hoặc Video) & mở khóa bài tiếp theo
     */
    @PostMapping("/lessons/{lessonId}/complete")
    public ResponseEntity<ApiResponse<LessonCompleteResponse>> completeLesson(
        @PathVariable UUID lessonId
    ) {
        UUID studentId = requireCurrentUserId();

        LessonCompleteResponse response = enrollmentService.completeLesson(studentId, lessonId);
        return ResponseEntity.ok(ApiResponse.ok(response));
    }

    /**
     * Endpoint: POST /api/v1/progress/sync
     * Đồng bộ tiến độ ngoại tuyến hàng loạt khi có mạng trở lại (Tối đa 50 bài/lần)
     */
    @PostMapping("/progress/sync")
    public ResponseEntity<ApiResponse<OfflineProgressSyncResponse>> syncOfflineProgress(
            @RequestBody @jakarta.validation.Valid OfflineProgressSyncRequest request
    ) {
        UUID studentId = requireCurrentUserId();

        OfflineProgressSyncResponse response = enrollmentService.syncOfflineProgress(studentId, request);
        return ResponseEntity.ok(ApiResponse.ok(response));
    }

    private UUID requireCurrentUserId() {
        UUID userId = UserContextHolder.getUserIdAsUuid();
        if (userId == null) {
            throw new UnauthorizedException(ErrorCode.UNAUTHORIZED, "Yêu cầu đăng nhập");
        }

        return userId;
    }
}