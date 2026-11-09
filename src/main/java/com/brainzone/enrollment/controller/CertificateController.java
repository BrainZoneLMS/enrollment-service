package com.brainzone.enrollment.controller;

import java.util.UUID;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.brainzone.enrollment.dto.response.ApiResponse;
import com.brainzone.enrollment.dto.response.CertificateResponse;
import com.brainzone.enrollment.service.EnrollmentService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@RestController 
@RequestMapping("/api/v1/certificates")
@RequiredArgsConstructor 
@Slf4j 
public class CertificateController {
    private final EnrollmentService enrollmentService;
    /**
     * Endpoint: GET /api/v1/certificates/{certificateUuid}
     * Tra cứu & xác minh giấy chứng nhận hoàn thành
     */
    @GetMapping("/{certificateUuid}")
    public ResponseEntity<ApiResponse<CertificateResponse>> getCertificate(
            @PathVariable UUID certificateUuid
    ) {
        log.info("Public verification request for certificateUuid: {}", certificateUuid);
        CertificateResponse response = enrollmentService.getCertificate(certificateUuid);
        return ResponseEntity.ok(ApiResponse.ok(response));
    }
}
