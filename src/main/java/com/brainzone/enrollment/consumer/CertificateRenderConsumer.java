package com.brainzone.enrollment.consumer;

import java.util.Optional;
import java.util.UUID;

import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.brainzone.enrollment.client.AuthClient;
import com.brainzone.enrollment.client.CourseGuardClient;
import com.brainzone.enrollment.config.RabbitMqConfig;
import com.brainzone.enrollment.dto.internal.AuthUserSummary;
import com.brainzone.enrollment.dto.internal.CourseMetadataResponse;
import com.brainzone.enrollment.dto.response.ApiResponse;
import com.brainzone.enrollment.entity.Certificate;
import com.brainzone.enrollment.enums.CertificatePdfStatus;
import com.brainzone.enrollment.event.EnrollmentEventFactory;
import com.brainzone.enrollment.repository.CertificateRepository;
import com.brainzone.enrollment.repository.OutboxEventRepository;
import com.brainzone.enrollment.service.CertificatePdfGenerator;
import com.brainzone.enrollment.service.CertificateStorageService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Phase 2 Certificate PDF Render Worker (DES-SRV-04 §1.2 & §6.2):
 * Lắng nghe `enrollment.certificate.render.queue` (bind `enrollment.course.completed`),
 * kiểm tra idempotent `pdf_status == READY`, chuyển `PENDING -> PROCESSING -> READY`,
 * lưu Object Key tĩnh `certificates/{certificateUuid}.pdf` và ghi Outbox `CERTIFICATE_ISSUED`
 * trong cùng transaction (triệt tiêu race condition 404 khi Notification gửi email).
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class CertificateRenderConsumer {

    private final CertificateRepository certificateRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final EnrollmentEventFactory enrollmentEventFactory;
    private final CertificatePdfGenerator certificatePdfGenerator;
    private final CertificateStorageService certificateStorageService;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private CourseGuardClient courseGuardClient;

    @Autowired(required = false)
    private AuthClient authClient;

    @RabbitListener(queues = RabbitMqConfig.CERTIFICATE_RENDER_QUEUE)
    @Transactional
    public void handleCertificateRender(String rawMessage) {
        JsonNode root;
        try {
            root = objectMapper.readTree(rawMessage);
        } catch (Exception e) {
            log.error("Invalid JSON received on {}: {}", RabbitMqConfig.CERTIFICATE_RENDER_QUEUE, e.getMessage());
            throw new IllegalArgumentException("Malformed COURSE_COMPLETED JSON", e);
        }

        JsonNode payload = root.path("payload");
        UUID enrollmentId = parseUuid(payload.path("enrollmentId").asText(null));
        UUID certificateUuid = parseUuid(payload.path("certificateUuid").asText(null));
        String studentEmail = payload.path("studentEmail").isMissingNode() || payload.path("studentEmail").isNull()
                ? null
                : payload.path("studentEmail").asText();

        Optional<Certificate> certOpt = Optional.empty();
        if (certificateUuid != null) {
            certOpt = certificateRepository.findByCertificateUuid(certificateUuid);
        }
        if (certOpt.isEmpty() && enrollmentId != null) {
            certOpt = certificateRepository.findByEnrollmentId(enrollmentId);
        }

        if (certOpt.isEmpty()) {
            log.warn("No certificate record found for enrollmentId={} certificateUuid={}", enrollmentId, certificateUuid);
            return;
        }

        Certificate certificate = certOpt.get();

        // Idempotent Check (DES-SRV-04 §6.2): Nếu pdf_status == READY -> bỏ qua không render lại
        if (certificate.getPdfStatus() == CertificatePdfStatus.READY) {
            log.info("Certificate {} is already READY. Skipping duplicate render.", certificate.getCertificateUuid());
            return;
        }

        // Phase 2: Enrich tên thật trước khi chốt PDF bất biến (BR-PROGRESS-03) -> PENDING -> PROCESSING -> READY
        enrichCertificateNames(certificate);

        certificate.setPdfStatus(CertificatePdfStatus.PROCESSING);
        String staticS3Key = "certificates/" + certificate.getCertificateUuid() + ".pdf";

        try {
            byte[] pdfBytes = certificatePdfGenerator.generatePdf(certificate);
            certificateStorageService.uploadPdf(staticS3Key, pdfBytes);
        } catch (Exception ex) {
            certificate.setPdfStatus(CertificatePdfStatus.FAILED);
            certificateRepository.save(certificate);
            log.error("Phase 2 Certificate PDF render/upload FAILED for certificateUuid={}: {}",
                    certificate.getCertificateUuid(), ex.getMessage(), ex);
            throw ex;
        }

        certificate.setPdfS3Key(staticS3Key);
        certificate.setPdfStatus(CertificatePdfStatus.READY);
        Certificate saved = certificateRepository.save(certificate);

        // Chỉ phát Outbox CERTIFICATE_ISSUED sau khi PDF đã upload MinIO thành công & READY
        outboxEventRepository.save(enrollmentEventFactory.createCertificateIssuedEvent(saved, studentEmail));

        log.info("Phase 2 Certificate PDF uploaded & READY! certificateUuid={} pdfS3Key={}",
                saved.getCertificateUuid(), saved.getPdfS3Key());
    }

    private void enrichCertificateNames(Certificate certificate) {
        if (isPlaceholderName(certificate.getStudentName(), "Student ") && authClient != null && certificate.getStudentId() != null) {
            try {
                ApiResponse<AuthUserSummary> userRes = authClient.getUserById(certificate.getStudentId());
                String resolvedName = userRes != null && userRes.getData() != null
                        ? userRes.getData().resolvedDisplayName()
                        : null;
                if (resolvedName != null && !resolvedName.isBlank()) {
                    certificate.setStudentName(resolvedName);
                }
            } catch (Exception ex) {
                log.warn("Failed to enrich studentName for certificateUuid={}: {}",
                        certificate.getCertificateUuid(), ex.getMessage());
            }
        }
        if (isPlaceholderName(certificate.getCourseTitle(), "Course ") && courseGuardClient != null && certificate.getCourseId() != null) {
            CourseMetadataResponse metadata = courseGuardClient.getCourseMetadataOptional(certificate.getCourseId());
            if (metadata != null && metadata.title() != null && !metadata.title().isBlank()) {
                certificate.setCourseTitle(metadata.title().trim());
            }
        }
    }

    private boolean isPlaceholderName(String value, String prefix) {
        return value == null || value.isBlank() || value.startsWith(prefix);
    }

    private UUID parseUuid(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
