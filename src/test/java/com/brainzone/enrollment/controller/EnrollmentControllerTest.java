package com.brainzone.enrollment.controller;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.test.web.servlet.MockMvc;

import com.brainzone.enrollment.dto.request.HeartbeatRequest;
import com.brainzone.enrollment.dto.request.OfflineProgressSyncRequest;
import com.brainzone.enrollment.dto.request.PlaybackSessionRequest;
import com.brainzone.enrollment.dto.response.EnrollmentResponse;
import com.brainzone.enrollment.dto.response.HeartbeatResponse;
import com.brainzone.enrollment.dto.response.LessonCompleteResponse;
import com.brainzone.enrollment.dto.response.OfflineProgressSyncResponse;
import com.brainzone.enrollment.dto.response.PlaybackSessionResponse;
import com.brainzone.enrollment.enums.EnrollmentStatus;
import com.brainzone.enrollment.enums.LessonProgressStatus;
import com.brainzone.enrollment.enums.LessonType;
import com.brainzone.enrollment.exception.EnrollmentErrorCode;
import com.brainzone.enrollment.exception.EnrollmentException;
import com.brainzone.enrollment.exception.GlobalExceptionHandler;
import com.brainzone.enrollment.service.EnrollmentService;
import com.brainzone.enrollment.service.EnrollmentService.EnrollmentResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lms.common.context.UserContext;
import com.lms.common.context.UserContextHolder;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(EnrollmentController.class)
@Import(GlobalExceptionHandler.class)
class EnrollmentControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private EnrollmentService enrollmentService;

    private UUID studentId;

    @BeforeEach
    void setUp() {
        studentId = UUID.randomUUID();
        UserContextHolder.setContext(UserContext.builder()
                .userId(studentId.toString())
                .roles(Set.of("ROLE_STUDENT"))
                .build());
    }

    @AfterEach
    void tearDown() {
        UserContextHolder.clearContext();
    }

    @Test
    @DisplayName("POST /api/v1/lessons/{lessonId}/playback-session khớp Gateway (không dư /courses)")
    void createPlaybackSession_ShouldMatchGatewayRoute() throws Exception {
        UUID lessonId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        PlaybackSessionRequest request = new PlaybackSessionRequest();
        request.setDeviceId("web-chrome-1");

        when(enrollmentService.createPlaybackSession(studentId, lessonId, "web-chrome-1"))
                .thenReturn(PlaybackSessionResponse.builder()
                        .lessonId(lessonId)
                        .sessionId(sessionId)
                        .videoSourceType("MINIO")
                        .playbackUrl("https://minio.local/video.mp4")
                        .lastStopPosition(0)
                        .durationSeconds(300)
                        .heartbeatIntervalSeconds(10)
                        .isFreePreview(false)
                        .build());

        mockMvc.perform(post("/api/v1/lessons/{lessonId}/playback-session", lessonId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sessionId").value(sessionId.toString()));
    }

    @Test
    @DisplayName("POST /api/v1/lessons/{lessonId}/heartbeat khớp Gateway (không dư /courses)")
    void processHeartbeat_ShouldMatchGatewayRoute() throws Exception {
        UUID lessonId = UUID.randomUUID();
        HeartbeatRequest request = new HeartbeatRequest();
        request.setSessionId(UUID.randomUUID());
        request.setDeviceId("web-chrome-1");
        request.setCurrentPositionSeconds(10);
        request.setDurationSeconds(300);

        when(enrollmentService.processHeartbeat(eq(studentId), eq(lessonId), any(HeartbeatRequest.class)))
                .thenReturn(HeartbeatResponse.builder()
                        .acknowledged(true)
                        .nextHeartbeatSeconds(10)
                        .isCompleted(false)
                        .build());

        mockMvc.perform(post("/api/v1/lessons/{lessonId}/heartbeat", lessonId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.acknowledged").value(true));
    }

    @Test
    @DisplayName("POST /api/v1/lessons/{lessonId}/complete khớp Gateway (không dư /courses)")
    void completeLesson_ShouldMatchGatewayRoute() throws Exception {
        UUID lessonId = UUID.randomUUID();

        when(enrollmentService.completeLesson(studentId, lessonId))
                .thenReturn(LessonCompleteResponse.builder()
                        .lessonId(lessonId)
                        .lessonStatus(LessonProgressStatus.COMPLETED)
                        .progressPercent(new BigDecimal("50.00"))
                        .isCourseCompleted(false)
                        .build());

        mockMvc.perform(post("/api/v1/lessons/{lessonId}/complete", lessonId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.lessonStatus").value("COMPLETED"));
    }

    @Test
    @DisplayName("POST /api/v1/progress/sync khớp Gateway (không dư /courses)")
    void syncOfflineProgress_ShouldMatchGatewayRoute() throws Exception {
        UUID courseId = UUID.randomUUID();
        UUID lessonId = UUID.randomUUID();

        OfflineProgressSyncRequest.SyncItem item = new OfflineProgressSyncRequest.SyncItem();
        item.setLessonId(lessonId);
        item.setLessonType(LessonType.READING);
        item.setIsCompleted(true);

        OfflineProgressSyncRequest request = new OfflineProgressSyncRequest();
        request.setCourseId(courseId);
        request.setDeviceId("mobile-1");
        request.setSyncItems(List.of(item));

        when(enrollmentService.syncOfflineProgress(eq(studentId), any(OfflineProgressSyncRequest.class)))
                .thenReturn(OfflineProgressSyncResponse.builder()
                        .syncedCount(1)
                        .courseProgressPercent(new BigDecimal("25.00"))
                        .isCourseCompleted(false)
                        .syncedAt(OffsetDateTime.now())
                        .build());

        mockMvc.perform(post("/api/v1/progress/sync")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.syncedCount").value(1));
    }

    @Test
    @DisplayName("Route cũ bị dư tiền tố /courses/lessons/{lessonId}/complete không còn tồn tại (404)")
    void legacyPrefixedRoute_ShouldReturn404() throws Exception {
        mockMvc.perform(post("/api/v1/courses/lessons/{lessonId}/complete", UUID.randomUUID()))
                .andExpect(status().isNotFound());
    }

    @Test
    @DisplayName("POST /api/v1/courses/{courseId}/enroll vẫn giữ tiền tố /courses và trả 200 khi idempotent")
    void enrollCourse_ShouldKeepCoursesPrefix() throws Exception {
        UUID courseId = UUID.randomUUID();
        EnrollmentResponse response = EnrollmentResponse.builder()
                .enrollmentId(UUID.randomUUID())
                .courseId(courseId)
                .status(EnrollmentStatus.COMPLETED)
                .progressPercent(new BigDecimal("100.00"))
                .build();

        when(enrollmentService.enrollCourse(studentId, courseId))
                .thenReturn(new EnrollmentResult(response, false));

        mockMvc.perform(post("/api/v1/courses/{courseId}/enroll", courseId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));
    }

    @Test
    @DisplayName("Sequential Lock trả 403 LESSON_LOCKED chuẩn RFC 7807")
    void completeLesson_WhenLocked_ShouldReturn403LessonLocked() throws Exception {
        UUID lessonId = UUID.randomUUID();
        when(enrollmentService.completeLesson(studentId, lessonId))
                .thenThrow(new EnrollmentException(EnrollmentErrorCode.LESSON_LOCKED));

        mockMvc.perform(post("/api/v1/lessons/{lessonId}/complete", lessonId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("LESSON_LOCKED"))
                .andExpect(jsonPath("$.status").value(403));
    }

    @Test
    @DisplayName("GlobalExceptionHandler bắt DataIntegrityViolationException trả 409 RFC 7807 thay vì 500")
    void enrollCourse_WhenDataIntegrityViolationEscapes_ShouldReturn409Conflict() throws Exception {
        UUID courseId = UUID.randomUUID();
        when(enrollmentService.enrollCourse(studentId, courseId))
                .thenThrow(new DataIntegrityViolationException("duplicate key"));

        mockMvc.perform(post("/api/v1/courses/{courseId}/enroll", courseId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_CONFLICT"))
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    @DisplayName("GlobalExceptionHandler bắt ObjectOptimisticLockingFailureException trả 409 RFC 7807 thay vì 500")
    void enrollCourse_WhenOptimisticLockFailureEscapes_ShouldReturn409Conflict() throws Exception {
        UUID courseId = UUID.randomUUID();
        when(enrollmentService.enrollCourse(studentId, courseId))
                .thenThrow(new ObjectOptimisticLockingFailureException("Enrollment", courseId));

        mockMvc.perform(post("/api/v1/courses/{courseId}/enroll", courseId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("CONCURRENT_CONFLICT"))
                .andExpect(jsonPath("$.status").value(409));
    }

    @Test
    @DisplayName("POST /api/v1/courses/{courseId}/enroll với ROLE_INSTRUCTOR phải trả 403 FORBIDDEN_OPERATION")
    void enrollCourse_WhenInstructorRole_ShouldReturn403() throws Exception {
        UUID courseId = UUID.randomUUID();
        UserContextHolder.setContext(UserContext.builder()
                .userId(studentId.toString())
                .roles(Set.of("ROLE_INSTRUCTOR"))
                .build());

        mockMvc.perform(post("/api/v1/courses/{courseId}/enroll", courseId)
                        .header("X-User-Roles", "ROLE_INSTRUCTOR"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN_OPERATION"))
                .andExpect(jsonPath("$.status").value(403));

        verify(enrollmentService, never()).enrollCourse(any(), any());
    }

    @Test
    @DisplayName("POST /api/v1/courses/{courseId}/enroll với ROLE_ADMIN phải trả 403 FORBIDDEN_OPERATION")
    void enrollCourse_WhenAdminRole_ShouldReturn403() throws Exception {
        UUID courseId = UUID.randomUUID();
        UserContextHolder.setContext(UserContext.builder()
                .userId(studentId.toString())
                .roles(Set.of("ROLE_ADMIN"))
                .build());

        mockMvc.perform(post("/api/v1/courses/{courseId}/enroll", courseId)
                        .header("X-User-Roles", "ROLE_ADMIN"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN_OPERATION"))
                .andExpect(jsonPath("$.status").value(403));

        verify(enrollmentService, never()).enrollCourse(any(), any());
    }

    @Test
    @DisplayName("POST /api/v1/courses/{courseId}/enroll khi thiếu role phải trả 403 FORBIDDEN_OPERATION")
    void enrollCourse_WhenMissingRole_ShouldReturn403() throws Exception {
        UUID courseId = UUID.randomUUID();
        UserContextHolder.setContext(UserContext.builder()
                .userId(studentId.toString())
                .roles(Set.of())
                .build());

        mockMvc.perform(post("/api/v1/courses/{courseId}/enroll", courseId))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("FORBIDDEN_OPERATION"))
                .andExpect(jsonPath("$.status").value(403));

        verify(enrollmentService, never()).enrollCourse(any(), any());
    }
}
