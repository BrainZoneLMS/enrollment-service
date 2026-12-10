package com.brainzone.enrollment.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.brainzone.enrollment.dto.response.ApiResponse;
import com.brainzone.enrollment.dto.response.MyEnrollmentItemResponse;
import com.brainzone.enrollment.dto.response.PaginationMetadata;
import com.brainzone.enrollment.enums.EnrollmentStatus;
import com.brainzone.enrollment.service.EnrollmentService;
import com.lms.common.context.UserContextHolder;
import com.lms.common.enums.ErrorCode;
import com.lms.common.exception.UnauthorizedException;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
@Slf4j
public class StudentEnrollmentController {
    private final EnrollmentService enrollmentService;

    /**
     * Endpoint: GET /api/v1/me/enrollments
     * Bảng điều khiển học tập cá nhân - Lấy danh sách khóa học của học viên (có phân trang)
     */
    @GetMapping("/enrollments")
    public ResponseEntity<ApiResponse<List<MyEnrollmentItemResponse>>> getMyEnrollments(
        @RequestParam(required = false) EnrollmentStatus status,
        @PageableDefault(page = 0, size = 20, sort = "updatedAt", direction = Sort.Direction.DESC) Pageable pageable
    ) {
        UUID studentId = requireCurrentUserId();

        Page<MyEnrollmentItemResponse> pageResult = enrollmentService.getMyEnrollments(studentId, status, pageable);

        PaginationMetadata pagination = PaginationMetadata.builder()
                .page(pageResult.getNumber())
                .size(pageResult.getSize())
                .totalElements(pageResult.getTotalElements())
                .totalPages(pageResult.getTotalPages())
                .last(pageResult.isLast())
                .build();
        return ResponseEntity.ok(ApiResponse.paged(pageResult.getContent(), pagination));
    }

    private UUID requireCurrentUserId() {
        UUID userId = UserContextHolder.getUserIdAsUuid();
        if (userId == null) {
            throw new UnauthorizedException(ErrorCode.UNAUTHORIZED, "Yêu cầu đăng nhập");
        }
        return userId;
    }
}
