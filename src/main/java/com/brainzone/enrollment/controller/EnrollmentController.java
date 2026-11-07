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
import com.brainzone.enrollment.dto.response.CourseProgressResponse;
import com.brainzone.enrollment.dto.response.PlaybackSessionResponse;
import com.brainzone.enrollment.dto.request.HeartbeatRequest;
import com.brainzone.enrollment.dto.response.HeartbeatResponse;
import com.brainzone.enrollment.dto.response.LessonCompleteResponse;
import com.brainzone.enrollment.dto.request.OfflineProgressSyncRequest;
import com.brainzone.enrollment.dto.response.OfflineProgressSyncResponse;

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

    /**
     * Endpoint: GET /api/v1/courses/{courseId}/progress
     * Lấy toàn bộ cây tiến độ bài học & quiz kèm trạng thái mở khóa tuần tự
     */
    @GetMapping("/{courseId}/progress")
    public ResponseEntity<ApiResponse<CourseProgressResponse>> getCourseProgress(
            @PathVariable UUID courseId,
            @RequestHeader(value = "X-User-Id", required = false) String userIdHeader
    ){
        UUID studentId = (userIdHeader != null && !userIdHeader.isBlank())
                ? UUID.fromString(userIdHeader)
                : DEFAULT_LOCAL_STUDENT_ID;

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
            @RequestBody @jakarta.validation.Valid com.brainzone.enrollment.dto.request.PlaybackSessionRequest request,
            @RequestHeader(value = "X-User-Id", required = false) String userIdHeader
    ) {
        UUID studentId = (userIdHeader != null && !userIdHeader.isBlank())
                ? UUID.fromString(userIdHeader)
                : DEFAULT_LOCAL_STUDENT_ID;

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
            @RequestBody @jakarta.validation.Valid HeartbeatRequest request,
            @RequestHeader(value = "X-User-Id", required = false) String userIdHeader
    ) {
        UUID studentId = (userIdHeader != null && !userIdHeader.isBlank())
                ? UUID.fromString(userIdHeader)
                : DEFAULT_LOCAL_STUDENT_ID;

        HeartbeatResponse response = enrollmentService.processHeartbeat(studentId, lessonId, request);
        return ResponseEntity.ok(ApiResponse.ok(response));
    }

    /**
     * Endpoint: POST /api/v1/courses/lessons/{lessonId}/complete
     * Đánh dấu hoàn thành bài học (Reading hoặc Video) & mở khóa bài tiếp theo
     */
    @PostMapping("/lessons/{lessonId}/complete")
    public ResponseEntity<ApiResponse<LessonCompleteResponse>> completeLesson(
        @PathVariable UUID lessonId,
        @RequestHeader(value = "X-User-Id", required = false) String userIdHeader
    ) {
        UUID studentId = (userIdHeader != null && !userIdHeader.isBlank())
                ? UUID.fromString(userIdHeader)
                : DEFAULT_LOCAL_STUDENT_ID;

        LessonCompleteResponse response = enrollmentService.completeLesson(studentId, lessonId);
        return ResponseEntity.ok(ApiResponse.ok(response));
    }

    /**
     * Endpoint: POST /api/v1/courses/progress/sync
     * Đồng bộ tiến độ ngoại tuyến hàng loạt khi có mạng trở lại (Tối đa 50 bài/lần)
     */
    @PostMapping("/progress/sync")
    public ResponseEntity<ApiResponse<OfflineProgressSyncResponse>> syncOfflineProgress(
            @RequestBody @jakarta.validation.Valid OfflineProgressSyncRequest request,
            @RequestHeader(value = "X-User-Id", required = false) String userIdHeader
    ) {
        UUID studentId = (userIdHeader != null && !userIdHeader.isBlank())
                ? UUID.fromString(userIdHeader)
                : DEFAULT_LOCAL_STUDENT_ID;

        OfflineProgressSyncResponse response = enrollmentService.syncOfflineProgress(studentId, request);
        return ResponseEntity.ok(ApiResponse.ok(response));
    }
}