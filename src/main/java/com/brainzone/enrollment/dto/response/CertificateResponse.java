package com.brainzone.enrollment.dto.response;

import java.time.OffsetDateTime;
import java.util.UUID;

import com.brainzone.enrollment.enums.CertificatePdfStatus;
import com.fasterxml.jackson.annotation.JsonInclude;

import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
@JsonInclude(JsonInclude.Include.NON_NULL)
public class CertificateResponse {
    private UUID certificateUuid;
    private UUID courseId;
    private String courseTitle;
    private UUID studentId;
    private String studentName;
    private OffsetDateTime issuedAt;
    private CertificatePdfStatus pdfStatus;
    private String downloadUrl;
}