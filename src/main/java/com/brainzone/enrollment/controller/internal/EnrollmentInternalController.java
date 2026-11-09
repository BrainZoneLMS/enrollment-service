package com.brainzone.enrollment.controller.internal;

import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.brainzone.enrollment.dto.response.EnrollmentCheckResponse;
import com.brainzone.enrollment.service.EnrollmentService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@RestController 
@RequestMapping("/internal/enrollments")
@RequiredArgsConstructor 
@Slf4j 
public class EnrollmentInternalController{
    private final EnrollmentService enrollmentService;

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
        log.info("Internal check request: studentId={}, courseId={}, quizId={}", studentId, courseId, quizId);
        EnrollmentCheckResponse response = enrollmentService.checkEnrollment(studentId, courseId, quizId);
        return ResponseEntity.ok(response);
    }
}