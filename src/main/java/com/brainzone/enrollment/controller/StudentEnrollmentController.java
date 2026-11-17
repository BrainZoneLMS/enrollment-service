package com.brainzone.enrollment.controller;

import java.util.List;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.brainzone.enrollment.dto.response.ApiResponse;
import com.brainzone.enrollment.dto.response.MyEnrollmentItemResponse;
import com.brainzone.enrollment.dto.response.PaginationMetadata;
import com.brainzone.enrollment.enums.EnrollmentStatus;
import com.brainzone.enrollment.service.EnrollmentService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@RestController
@RequestMapping("/api/v1/me")
@RequiredArgsConstructor
@Slf4j
public class StudentEnrollmentController {
    private static final UUID DEFAULT_LOCAL_STUDENT_ID = UUID.fromString("11111111-1111-1111-1111-111111111111");

    private final EnrollmentService enrollmentService;

    /**
     * Endpoint: GET /api/v1/me/enrollments
     * Bảng điều khiển học tập cá nhân - Lấy danh sách khóa học của học viên (có phân trang)
     */
    @GetMapping("/enrollments")
    public ResponseEntity<ApiResponse<List<MyEnrollmentItemResponse>>> getMyEnrollments(
        @RequestParam(required = false) EnrollmentStatus status,
        @PageableDefault(page = 0, size = 20, sort = "updatedAt", direction = Sort.Direction.DESC) Pageable pageable,
        @RequestHeader(value = "X-User-Id", required = false) String userIdHeader
    ) {
        UUID studentId = (userIdHeader != null && !userIdHeader.isBlank())
                ? UUID.fromString(userIdHeader)
                : DEFAULT_LOCAL_STUDENT_ID;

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
}
