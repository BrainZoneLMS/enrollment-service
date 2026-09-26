package com.brainzone.enrollment.controller.internal;

import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.brainzone.enrollment.dto.response.EnrollmentCheckResponse;

@RestController 
@RequestMapping("/internal/enrollments")
public class EnrollmentInternalController{

    /**
     * Endpoint nội bộ phục vụ OpenFeign call từ Assessment Service
     * và Community Service.
     */
    @GetMapping("/check")
    public ResponseEntity<EnrollmentCheckResponse> checkEnrollment(
        @RequestParam UUID studentId,
        @RequestParam UUID courseId,
        @RequestParam(required = false) UUID quizId
    ){
        // Trả về mock DTO hợp lệ, HTTP 200 OK
        return ResponseEntity.ok(EnrollmentCheckResponse.mockAllowed());
    }
}