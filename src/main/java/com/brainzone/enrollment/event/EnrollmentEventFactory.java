package com.brainzone.enrollment.event;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Component;

import com.brainzone.enrollment.entity.Certificate;
import com.brainzone.enrollment.entity.Enrollment;
import com.brainzone.enrollment.entity.OutboxEvent;
import com.brainzone.enrollment.enums.OutboxStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lms.common.context.UserContextHolder;
import com.lms.common.event.DomainEventEnvelope;

import lombok.RequiredArgsConstructor;

/**
 * Factory dựng DomainEventEnvelope chuẩn 7 trường (lms-common, ADR-001, DES-SRV-04 §6.1)
 * cho 3 sự kiện chính thức: ENROLLMENT_CREATED, COURSE_COMPLETED, CERTIFICATE_ISSUED.
 */
@Component
@RequiredArgsConstructor
public class EnrollmentEventFactory {

    public static final String PRODUCER_NAME = "enrollment-service";
    public static final String EVENT_ENROLLMENT_CREATED = "ENROLLMENT_CREATED";
    public static final String EVENT_COURSE_COMPLETED = "COURSE_COMPLETED";
    public static final String EVENT_CERTIFICATE_ISSUED = "CERTIFICATE_ISSUED";

    private final ObjectMapper objectMapper;

    public OutboxEvent createEnrollmentCreatedEvent(Enrollment enrollment) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("enrollmentId", enrollment.getId());
        payload.put("studentId", enrollment.getStudentId());
        payload.put("courseId", enrollment.getCourseId());
        payload.put("studentEmail", UserContextHolder.getEmail());
        payload.put("isSequential", enrollment.getIsSequential());
        payload.put("enrolledAt", enrollment.getCreatedAt() != null ? enrollment.getCreatedAt().toInstant() : Instant.now());

        return buildOutboxEvent("ENROLLMENT", enrollment.getId(), EVENT_ENROLLMENT_CREATED, payload);
    }

    public OutboxEvent createCourseCompletedEvent(Enrollment enrollment, Certificate certificate, long totalLessons, long totalQuizzes) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("enrollmentId", enrollment.getId());
        payload.put("studentId", enrollment.getStudentId());
        payload.put("courseId", enrollment.getCourseId());
        payload.put("studentEmail", UserContextHolder.getEmail());
        payload.put("certificateId", certificate != null ? certificate.getId() : null);
        payload.put("certificateUuid", certificate != null ? certificate.getCertificateUuid() : null);
        payload.put("totalLessonsCompleted", totalLessons);
        payload.put("totalQuizzesPassed", totalQuizzes);
        payload.put("completedAt", enrollment.getCompletedAt() != null ? enrollment.getCompletedAt().toInstant() : Instant.now());

        return buildOutboxEvent("ENROLLMENT", enrollment.getId(), EVENT_COURSE_COMPLETED, payload);
    }

    public OutboxEvent createCertificateIssuedEvent(Certificate certificate, String studentEmail) {
        String uuidStr = certificate.getCertificateUuid().toString();
        String downloadPath = "/api/v1/certificates/" + uuidStr + "/download";
        String downloadEndpoint = "/api/v1/certificates/" + uuidStr;
        String verificationUrl = "/verify/" + uuidStr;

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("certificateId", certificate.getId());
        payload.put("certificateUuid", certificate.getCertificateUuid());
        payload.put("enrollmentId", certificate.getEnrollmentId());
        payload.put("courseId", certificate.getCourseId());
        payload.put("courseTitle", certificate.getCourseTitle());
        payload.put("studentId", certificate.getStudentId());
        payload.put("studentName", certificate.getStudentName());
        payload.put("studentEmail", studentEmail);
        payload.put("issuedAt", certificate.getIssuedAt() != null ? certificate.getIssuedAt().toInstant() : Instant.now());
        payload.put("pdfS3Key", certificate.getPdfS3Key());
        payload.put("downloadUrl", downloadPath);
        payload.put("downloadEndpoint", downloadEndpoint);
        payload.put("verificationUrl", verificationUrl);

        return buildOutboxEvent("CERTIFICATE", certificate.getId(), EVENT_CERTIFICATE_ISSUED, payload);
    }

    private OutboxEvent buildOutboxEvent(String aggregateType, UUID aggregateId, String eventType, Map<String, Object> payload) {
        String correlationId = UserContextHolder.getCorrelationId();
        if (correlationId == null || correlationId.isBlank()) {
            correlationId = UUID.randomUUID().toString();
        }

        DomainEventEnvelope<Map<String, Object>> envelope = DomainEventEnvelope.of(
                eventType,
                PRODUCER_NAME,
                correlationId,
                aggregateId.toString(),
                payload
        );

        try {
            String json = objectMapper.writeValueAsString(envelope);
            return OutboxEvent.builder()
                    .aggregateType(aggregateType)
                    .aggregateId(aggregateId)
                    .eventType(eventType)
                    .payload(json)
                    .status(OutboxStatus.PENDING)
                    .build();
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize outbox event " + eventType, e);
        }
    }
}
