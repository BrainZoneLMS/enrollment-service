package com.brainzone.enrollment.controller;

import java.util.UUID;

import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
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

    /**
     * Endpoint: GET /api/v1/certificates/{certificateUuid}/download
     * Tải trực tiếp tệp PDF Giấy chứng nhận hoàn thành khóa học
     */
    @GetMapping(value = "/{certificateUuid}/download", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<byte[]> downloadCertificate(
            @PathVariable UUID certificateUuid
    ) {
        log.info("Certificate PDF download request for certificateUuid: {}", certificateUuid);
        byte[] pdfBytes = enrollmentService.downloadCertificatePdf(certificateUuid);

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_PDF);
        headers.setContentDisposition(
                ContentDisposition.attachment()
                        .filename("Certificate-" + certificateUuid + ".pdf")
                        .build()
        );
        return ResponseEntity.ok().headers(headers).body(pdfBytes);
    }
}
