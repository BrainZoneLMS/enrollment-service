package com.brainzone.enrollment.client;

import java.util.UUID;

import org.springframework.stereotype.Component;

import com.brainzone.enrollment.dto.internal.CourseMetadataResponse;
import com.brainzone.enrollment.dto.internal.CourseStructureResponse;
import com.brainzone.enrollment.dto.internal.LessonVideoUrlResponse;
import com.brainzone.enrollment.exception.EnrollmentErrorCode;
import com.brainzone.enrollment.exception.EnrollmentException;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Cổng bảo vệ Resilience4j (CircuitBreaker + Retry) cho lời gọi OpenFeign sang Course Service (DES-SRV-04 §6.3).
 * Áp dụng Fail-Closed tuyệt đối: trả 503 COURSE_SERVICE_UNAVAILABLE khi mạch mở, timeout hoặc lỗi kết nối.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class CourseGuardClient {

    public static final String CIRCUIT_BREAKER_NAME = "enrollmentToCourse";

    private final CourseClient courseClient;

    @CircuitBreaker(name = CIRCUIT_BREAKER_NAME, fallbackMethod = "getCourseStructureFallback")
    @Retry(name = CIRCUIT_BREAKER_NAME)
    public CourseStructureResponse getCourseStructure(UUID courseId) {
        return courseClient.getCourseStructure(courseId);
    }

    public CourseStructureResponse getCourseStructureFallback(UUID courseId, Throwable ex) {
        if (ex instanceof EnrollmentException ee) {
            throw ee;
        }
        logFailure("getCourseStructure", courseId, ex);
        throw new EnrollmentException(EnrollmentErrorCode.COURSE_SERVICE_UNAVAILABLE);
    }

    @CircuitBreaker(name = CIRCUIT_BREAKER_NAME, fallbackMethod = "getLessonVideoUrlFallback")
    @Retry(name = CIRCUIT_BREAKER_NAME)
    public LessonVideoUrlResponse getLessonVideoUrl(UUID lessonId) {
        LessonVideoUrlResponse response = courseClient.getLessonVideoUrl(lessonId);
        if (response == null) {
            throw new EnrollmentException(EnrollmentErrorCode.COURSE_SERVICE_UNAVAILABLE);
        }
        return response;
    }

    public LessonVideoUrlResponse getLessonVideoUrlFallback(UUID lessonId, Throwable ex) {
        if (ex instanceof EnrollmentException ee) {
            throw ee;
        }
        logFailure("getLessonVideoUrl", lessonId, ex);
        throw new EnrollmentException(EnrollmentErrorCode.COURSE_SERVICE_UNAVAILABLE);
    }

    /**
     * Lấy metadata khóa học phục vụ enrich tên khóa học / giảng viên (fail-open trả null nếu lỗi).
     */
    public CourseMetadataResponse getCourseMetadataOptional(UUID courseId) {
        if (courseId == null) {
            return null;
        }
        try {
            return courseClient.getCourseMetadata(courseId);
        } catch (Exception ex) {
            log.warn("Optional Course Service metadata lookup failed for courseId={}: {}", courseId, ex.getMessage());
            return null;
        }
    }

    /**
     * Lấy cấu trúc giáo trình (chương/bài + thứ tự) phục vụ enrich dữ liệu hiển thị (fail-open trả null nếu lỗi).
     * Dùng cho các tính năng đọc không mang tính bảo mật như Sổ tay ghi chú, không áp dụng Fail-Closed.
     */
    public CourseStructureResponse getCourseStructureOptional(UUID courseId) {
        if (courseId == null) {
            return null;
        }
        try {
            return courseClient.getCourseStructure(courseId);
        } catch (Exception ex) {
            log.warn("Optional Course Service structure lookup failed for courseId={}: {}", courseId, ex.getMessage());
            return null;
        }
    }

    private void logFailure(String operation, UUID id, Throwable ex) {
        if (ex instanceof CallNotPermittedException) {
            log.error("CircuitBreaker '{}' is OPEN during {}({})", CIRCUIT_BREAKER_NAME, operation, id);
        } else {
            log.error("Course Service call {}({}) failed (Fail-Closed): {}", operation, id, ex.getMessage());
        }
    }
}
