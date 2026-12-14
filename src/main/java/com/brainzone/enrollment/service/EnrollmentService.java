package com.brainzone.enrollment.service;

import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import com.brainzone.enrollment.dto.response.AdminEnrollmentMetricsResponse;
import com.brainzone.enrollment.dto.response.EnrollmentResponse;
import com.brainzone.enrollment.dto.response.CertificateResponse;
import com.brainzone.enrollment.dto.response.CourseEnrollmentStatusResponse;
import com.brainzone.enrollment.dto.response.CourseMetricsResponse;
import com.brainzone.enrollment.dto.response.CourseProgressResponse;
import com.brainzone.enrollment.dto.response.EnrollmentCheckResponse;
import com.brainzone.enrollment.dto.response.PlaybackSessionResponse;
import com.brainzone.enrollment.enums.EnrollmentStatus;
import com.brainzone.enrollment.dto.request.HeartbeatRequest;
import com.brainzone.enrollment.dto.response.HeartbeatResponse; 
import com.brainzone.enrollment.dto.response.LessonCompleteResponse;
import com.brainzone.enrollment.dto.request.OfflineProgressSyncRequest;
import com.brainzone.enrollment.dto.response.OfflineProgressSyncResponse;
import com.brainzone.enrollment.dto.response.PlatformMetricsResponse;
import com.brainzone.enrollment.dto.response.MyEnrollmentItemResponse;

public interface EnrollmentService {
    EnrollmentResult enrollCourse(UUID studentId, UUID courseId);

    // Record nhỏ giúp phân biệt bản ghi vừa TẠO MỚI (201) hay ĐÃ CÓ TỪ TRƯỚC (200)
    record EnrollmentResult(EnrollmentResponse data, boolean isNewlyCreated) {}

    CourseEnrollmentStatusResponse getEnrollmentStatus(UUID studentId, UUID courseId);

    CourseProgressResponse getCourseProgress(UUID studentId, UUID courseId);

    PlaybackSessionResponse createPlaybackSession(UUID studentId, UUID lessonId, String deviceId);

    HeartbeatResponse processHeartbeat(UUID studentId, UUID lessonId, com.brainzone.enrollment.dto.request.HeartbeatRequest request);

    LessonCompleteResponse completeLesson(UUID studentId, UUID lessonId);

    OfflineProgressSyncResponse syncOfflineProgress(UUID studentId, OfflineProgressSyncRequest request);

    Page<MyEnrollmentItemResponse> getMyEnrollments(UUID studentId, EnrollmentStatus status, Pageable pageable);

    CertificateResponse getCertificate(UUID certificateUuid);

    byte[] downloadCertificatePdf(UUID certificateUuid);

    EnrollmentCheckResponse checkEnrollment(UUID studentId, UUID courseId, UUID quizId);

    CourseMetricsResponse getCourseMetrics(UUID courseId);

    PlatformMetricsResponse getPlatformMetrics();

    AdminEnrollmentMetricsResponse getAdminDashboardMetrics(String range);
}