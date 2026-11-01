package com.brainzone.enrollment.service;

import java.util.UUID;
import com.brainzone.enrollment.dto.response.EnrollmentResponse;
import com.brainzone.enrollment.dto.response.CourseEnrollmentStatusResponse;

public interface EnrollmentService {
    EnrollmentResult enrollCourse(UUID studentId, UUID courseId);

    // Record nhỏ giúp phân biệt bản ghi vừa TẠO MỚI (201) hay ĐÃ CÓ TỪ TRƯỚC (200)
    record EnrollmentResult(EnrollmentResponse data, boolean isNewlyCreated) {}

    CourseEnrollmentStatusResponse getEnrollmentStatus(UUID studentId, UUID courseId);
}