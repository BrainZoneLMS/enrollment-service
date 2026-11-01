package com.brainzone.enrollment.service.impl;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.brainzone.enrollment.dto.response.EnrollmentResponse;
import com.brainzone.enrollment.entity.Enrollment;
import com.brainzone.enrollment.enums.EnrollmentStatus;
import com.brainzone.enrollment.repository.EnrollmentRepository;
import com.brainzone.enrollment.service.EnrollmentService;
import com.brainzone.enrollment.dto.response.CourseEnrollmentStatusResponse;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@RequiredArgsConstructor
@Slf4j
public class EnrollmentServiceImpl implements EnrollmentService {
    private final EnrollmentRepository enrollmentRepository;

    @Override
    @Transactional
    public EnrollmentResult enrollCourse(UUID studentId, UUID courseId) {
        log.info("Processing enrollment: studentId={}, courseId={}", studentId, courseId);

        // 1. Kiểm tra tính Idempotent: Đã ghi danh chưa?
        Optional<Enrollment> existingOpt = enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId);

        if (existingOpt.isPresent()) {
            Enrollment existing = existingOpt.get();
            if (existing.getStatus() == EnrollmentStatus.ACTIVE) {
                log.info("Student already has ACTIVE enrollment. Returning existing record.");
                return new EnrollmentResult(EnrollmentResponse.fromEntity(existing), false); // isNewlyCreated = false
            }

            // Nếu đã từng CANCELLED -> Kích hoạt lại
            existing.setStatus(EnrollmentStatus.ACTIVE);
            existing.setLastAccessedAt(OffsetDateTime.now());
            Enrollment updated = enrollmentRepository.save(existing);
            return new EnrollmentResult(EnrollmentResponse.fromEntity(updated), false);
        }

        // 2. Tạo bản ghi ghi danh mới toanh (Tiến độ ban đầu 0%)
        Enrollment newEnrollment = Enrollment.builder()
                .studentId(studentId)
                .courseId(courseId)
                .status(EnrollmentStatus.ACTIVE)
                .progressPercent(BigDecimal.ZERO)
                // TODO: Khi xong API /internal/courses/{courseId}/structure thì gọi OpenFeign lấy isSequential thật thay cho false
                .isSequential(false) // Mặc định tự do, sau này có thể đồng bộ từ course-service
                .lastAccessedAt(OffsetDateTime.now())
                .build();

        Enrollment saved = enrollmentRepository.save(newEnrollment);
        log.info("New enrollment created successfully! enrollmentId={}", saved.getId());

        return new EnrollmentResult(EnrollmentResponse.fromEntity(saved), true); // isNewlyCreated = true
    }

    @Override
    @Transactional(readOnly = true)
    public CourseEnrollmentStatusResponse getEnrollmentStatus(UUID studentId, UUID courseId) {
        log.info("Checking enrollment status: studentId={}, courseId={}", studentId, courseId);

        if (studentId == null) {
            return CourseEnrollmentStatusResponse.notEnrolled(courseId);
        }

        //Tìm trong CSDL: có thì map sang fromEntity, không có thì trả về notEnrolled
        return enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId)
                .map(CourseEnrollmentStatusResponse::fromEntity)
                .orElseGet(() -> CourseEnrollmentStatusResponse.notEnrolled(courseId));
    }
}