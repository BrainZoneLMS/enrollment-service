package com.brainzone.enrollment.event;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.transaction.support.TransactionOperations;

import com.brainzone.enrollment.client.CourseGuardClient;
import com.brainzone.enrollment.config.RabbitMqConfig;
import com.brainzone.enrollment.consumer.CertificateRenderConsumer;
import com.brainzone.enrollment.consumer.EnrollmentEventConsumer;
import com.brainzone.enrollment.entity.Certificate;
import com.brainzone.enrollment.entity.ConsumedEvent;
import com.brainzone.enrollment.entity.CourseCompletion;
import com.brainzone.enrollment.entity.Enrollment;
import com.brainzone.enrollment.entity.OutboxEvent;
import com.brainzone.enrollment.entity.QuizProgress;
import com.brainzone.enrollment.enums.CertificatePdfStatus;
import com.brainzone.enrollment.enums.CertificateStatus;
import com.brainzone.enrollment.enums.EnrollmentStatus;
import com.brainzone.enrollment.enums.LessonProgressStatus;
import com.brainzone.enrollment.enums.OutboxStatus;
import com.brainzone.enrollment.repository.CertificateRepository;
import com.brainzone.enrollment.repository.ConsumedEventRepository;
import com.brainzone.enrollment.repository.CourseCompletionRepository;
import com.brainzone.enrollment.repository.EnrollmentRepository;
import com.brainzone.enrollment.repository.LessonProgressRepository;
import com.brainzone.enrollment.repository.OutboxEventRepository;
import com.brainzone.enrollment.repository.QuizProgressRepository;
import com.brainzone.enrollment.scheduler.OutboxPoller;
import com.brainzone.enrollment.service.CertificatePdfGenerator;
import com.brainzone.enrollment.service.CertificateStorageService;
import com.brainzone.enrollment.service.HeartbeatProgressBufferService;
import com.brainzone.enrollment.service.StreamMutexService;
import com.brainzone.enrollment.service.impl.EnrollmentServiceImpl;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.micrometer.core.instrument.MeterRegistry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EnrollmentP2Test {

    @Mock
    private OutboxEventRepository outboxEventRepository;
    @Mock
    private ConsumedEventRepository consumedEventRepository;
    @Mock
    private EnrollmentRepository enrollmentRepository;
    @Mock
    private LessonProgressRepository lessonProgressRepository;
    @Mock
    private QuizProgressRepository quizProgressRepository;
    @Mock
    private CertificateRepository certificateRepository;
    @Mock
    private CourseCompletionRepository courseCompletionRepository;

    private ObjectMapper objectMapper;
    private EnrollmentEventFactory eventFactory;
    private EnrollmentServiceImpl enrollmentService;

    static class RecordingRabbitTemplate extends RabbitTemplate {
        final List<String> exchanges = new ArrayList<>();
        final List<String> routingKeys = new ArrayList<>();
        final List<Message> messages = new ArrayList<>();

        @Override
        public void send(String exchange, String routingKey, Message message) {
            exchanges.add(exchange);
            routingKeys.add(routingKey);
            messages.add(message);
        }
    }

    static class RecordingCertificateStorageService extends CertificateStorageService {
        String lastUploadedKey;
        byte[] lastUploadedBytes;

        RecordingCertificateStorageService() {
            super((io.minio.MinioClient) null, "lms-attachments-private", 15);
        }

        @Override
        public void uploadPdf(String objectKey, byte[] pdfBytes) {
            this.lastUploadedKey = objectKey;
            this.lastUploadedBytes = pdfBytes;
        }

        @Override
        public String generatePresignedDownloadUrl(String objectKey) {
            return "http://localhost:9000/lms-attachments-private/" + objectKey + "?X-Amz-Expires=900";
        }
    }

    @BeforeEach
    void setUp() {
        objectMapper = new ObjectMapper();
        objectMapper.findAndRegisterModules();
        eventFactory = new EnrollmentEventFactory(objectMapper);
        enrollmentService = new EnrollmentServiceImpl(
                enrollmentRepository,
                lessonProgressRepository,
                quizProgressRepository,
                new StreamMutexService(null, objectMapper, (MeterRegistry) null),
                certificateRepository,
                null,
                objectMapper,
                new CourseGuardClient(null),
                TransactionOperations.withoutTransaction(),
                new HeartbeatProgressBufferService((StringRedisTemplate) null),
                courseCompletionRepository,
                outboxEventRepository,
                eventFactory,
                new RecordingCertificateStorageService()
        );
    }

    @Test
    @DisplayName("P2-8: OutboxPoller publish 3 sự kiện lên lms.events với routing key chính xác (KHÔNG tiền tố lms.) và chuyển PENDING -> SENT")
    void outboxPoller_PublishesAllThreeEventsWithExactRoutingKeys() {
        RecordingRabbitTemplate rabbitTemplate = new RecordingRabbitTemplate();
        OutboxPoller poller = new OutboxPoller(outboxEventRepository, rabbitTemplate);

        Enrollment enrollment = Enrollment.builder()
                .id(UUID.randomUUID())
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .isSequential(true)
                .status(EnrollmentStatus.COMPLETED)
                .completedAt(OffsetDateTime.now())
                .build();
        Certificate cert = Certificate.builder()
                .id(UUID.randomUUID())
                .certificateUuid(UUID.randomUUID())
                .enrollmentId(enrollment.getId())
                .studentId(enrollment.getStudentId())
                .courseId(enrollment.getCourseId())
                .studentName("Student A")
                .courseTitle("Spring Microservices")
                .issuedAt(OffsetDateTime.now())
                .pdfS3Key("certificates/test.pdf")
                .pdfStatus(CertificatePdfStatus.READY)
                .status(CertificateStatus.ACTIVE)
                .build();

        OutboxEvent e1 = eventFactory.createEnrollmentCreatedEvent(enrollment);
        OutboxEvent e2 = eventFactory.createCourseCompletedEvent(enrollment, cert, 5, 2);
        OutboxEvent e3 = eventFactory.createCertificateIssuedEvent(cert, "student@example.com");

        when(outboxEventRepository.findTop50ByStatusOrderByCreatedAtAsc(OutboxStatus.PENDING))
                .thenReturn(List.of(e1, e2, e3));

        poller.pollAndPublishPendingEvents();

        assertThat(rabbitTemplate.exchanges).containsExactly(
                RabbitMqConfig.LMS_EVENTS_EXCHANGE,
                RabbitMqConfig.LMS_EVENTS_EXCHANGE,
                RabbitMqConfig.LMS_EVENTS_EXCHANGE
        );
        assertThat(rabbitTemplate.routingKeys).containsExactly(
                "enrollment.course.created",
                "enrollment.course.completed",
                "enrollment.certificate.issued"
        );
        assertThat(e1.getStatus()).isEqualTo(OutboxStatus.SENT);
        assertThat(e2.getStatus()).isEqualTo(OutboxStatus.SENT);
        assertThat(e3.getStatus()).isEqualTo(OutboxStatus.SENT);
    }

    @Test
    @DisplayName("P2-9a: Idempotent Consumer xử lý QUIZ_SUBMITTED cập nhật quiz_progress, tính lại tiến độ và kích hoạt Phase 1 chứng chỉ")
    void consumer_HandlesQuizSubmittedIdempotentlyAndTriggersPhase1Certificate() {
        UUID eventId = UUID.randomUUID();
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID quizId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        UUID enrollmentId = UUID.randomUUID();

        Enrollment enrollment = Enrollment.builder()
                .id(enrollmentId)
                .studentId(studentId)
                .courseId(courseId)
                .status(EnrollmentStatus.ACTIVE)
                .progressPercent(new BigDecimal("50.00"))
                .build();
        QuizProgress quizProgress = QuizProgress.builder()
                .id(UUID.randomUUID())
                .enrollmentId(enrollmentId)
                .studentId(studentId)
                .courseId(courseId)
                .quizId(quizId)
                .bestScore(new BigDecimal("40.00"))
                .passed(false)
                .attemptCount(1)
                .build();

        String rawJson = """
                {
                  "eventId": "%s",
                  "eventType": "QUIZ_SUBMITTED",
                  "producer": "assessment-service",
                  "version": "1.0",
                  "payload": {
                    "attemptId": "%s",
                    "quizId": "%s",
                    "courseId": "%s",
                    "studentId": "%s",
                    "score": 90.00,
                    "bestScore": 90.00,
                    "passed": true
                  }
                }
                """.formatted(eventId, attemptId, quizId, courseId, studentId);

        when(consumedEventRepository.existsById(eventId)).thenReturn(false).thenReturn(true);
        when(enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId)).thenReturn(Optional.of(enrollment));
        when(quizProgressRepository.findByEnrollmentIdAndQuizId(enrollmentId, quizId)).thenReturn(Optional.of(quizProgress));
        when(enrollmentRepository.findById(enrollmentId)).thenReturn(Optional.of(enrollment));
        when(lessonProgressRepository.countByEnrollmentId(enrollmentId)).thenReturn(1L);
        when(lessonProgressRepository.countByEnrollmentIdAndStatus(enrollmentId, LessonProgressStatus.COMPLETED)).thenReturn(1L);
        when(quizProgressRepository.countByEnrollmentId(enrollmentId)).thenReturn(1L);
        when(quizProgressRepository.countByEnrollmentIdAndPassedTrue(enrollmentId)).thenReturn(1L);
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(inv -> inv.getArgument(0));
        when(courseCompletionRepository.findByEnrollmentId(enrollmentId)).thenReturn(Optional.empty());
        when(certificateRepository.findByEnrollmentId(enrollmentId)).thenReturn(Optional.empty());
        when(certificateRepository.save(any(Certificate.class))).thenAnswer(inv -> {
            Certificate c = inv.getArgument(0);
            c.setId(UUID.randomUUID());
            return c;
        });

        EnrollmentEventConsumer consumer = new EnrollmentEventConsumer(
                consumedEventRepository,
                enrollmentRepository,
                lessonProgressRepository,
                quizProgressRepository,
                enrollmentService,
                objectMapper
        );

        // Lần 1: xử lý thành công -> cập nhật quiz_progress, chuyển COMPLETED, tạo CourseCompletion + Certificate(PENDING) + Outbox COURSE_COMPLETED
        consumer.handleEnrollmentEvent(rawJson);

        assertThat(quizProgress.getPassed()).isTrue();
        assertThat(quizProgress.getBestScore()).isEqualByComparingTo("90.00");
        assertThat(quizProgress.getAttemptCount()).isEqualTo(2);
        assertThat(enrollment.getStatus()).isEqualTo(EnrollmentStatus.COMPLETED);
        verify(consumedEventRepository).save(any(ConsumedEvent.class));
        verify(courseCompletionRepository).save(any(CourseCompletion.class));

        ArgumentCaptor<Certificate> certCaptor = ArgumentCaptor.forClass(Certificate.class);
        verify(certificateRepository).save(certCaptor.capture());
        assertThat(certCaptor.getValue().getPdfStatus()).isEqualTo(CertificatePdfStatus.PENDING);
        assertThat(certCaptor.getValue().getCertificateUuid()).isNotNull();

        ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(outboxCaptor.capture());
        assertThat(outboxCaptor.getValue().getEventType()).isEqualTo(EnrollmentEventFactory.EVENT_COURSE_COMPLETED);

        // Lần 2 (duplicate eventId): bỏ qua hoàn toàn nhờ consumed_events
        consumer.handleEnrollmentEvent(rawJson);
        verify(consumedEventRepository).save(any(ConsumedEvent.class)); // vẫn chỉ 1 lần
    }

    @Test
    @DisplayName("P2-9b: COURSE_UPDATED chỉ đồng bộ delta cho học viên ACTIVE, bảo lưu bất biến học viên COMPLETED")
    void consumer_HandlesCourseUpdatedOnlyForActiveEnrollments() {
        UUID eventId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID activeEnrollmentId = UUID.randomUUID();
        UUID addedLessonId = UUID.randomUUID();
        UUID removedLessonId = UUID.randomUUID();
        UUID addedQuizId = UUID.randomUUID();

        Enrollment activeEnrollment = Enrollment.builder()
                .id(activeEnrollmentId)
                .studentId(UUID.randomUUID())
                .courseId(courseId)
                .status(EnrollmentStatus.ACTIVE)
                .build();

        String rawJson = """
                {
                  "eventId": "%s",
                  "eventType": "COURSE_UPDATED",
                  "producer": "course-service",
                  "version": "1.0",
                  "payload": {
                    "courseId": "%s",
                    "addedLessonIds": ["%s"],
                    "removedLessonIds": ["%s"],
                    "addedQuizIds": ["%s"],
                    "removedQuizIds": []
                  }
                }
                """.formatted(eventId, courseId, addedLessonId, removedLessonId, addedQuizId);

        when(consumedEventRepository.existsById(eventId)).thenReturn(false);
        when(enrollmentRepository.findByCourseIdAndStatus(courseId, EnrollmentStatus.ACTIVE))
                .thenReturn(List.of(activeEnrollment));
        when(lessonProgressRepository.existsByEnrollmentIdAndLessonId(activeEnrollmentId, addedLessonId)).thenReturn(false);
        when(quizProgressRepository.existsByEnrollmentIdAndQuizId(activeEnrollmentId, addedQuizId)).thenReturn(false);
        when(enrollmentRepository.findById(activeEnrollmentId)).thenReturn(Optional.of(activeEnrollment));
        when(lessonProgressRepository.countByEnrollmentId(activeEnrollmentId)).thenReturn(2L);
        when(lessonProgressRepository.countByEnrollmentIdAndStatus(activeEnrollmentId, LessonProgressStatus.COMPLETED)).thenReturn(1L);
        when(quizProgressRepository.countByEnrollmentId(activeEnrollmentId)).thenReturn(1L);
        when(quizProgressRepository.countByEnrollmentIdAndPassedTrue(activeEnrollmentId)).thenReturn(0L);
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(inv -> inv.getArgument(0));

        EnrollmentEventConsumer consumer = new EnrollmentEventConsumer(
                consumedEventRepository,
                enrollmentRepository,
                lessonProgressRepository,
                quizProgressRepository,
                enrollmentService,
                objectMapper
        );

        consumer.handleEnrollmentEvent(rawJson);

        verify(enrollmentRepository).findByCourseIdAndStatus(courseId, EnrollmentStatus.ACTIVE);
        verify(lessonProgressRepository).deleteByEnrollmentIdAndLessonIdIn(eq(activeEnrollmentId), eq(List.of(removedLessonId)));
        verify(lessonProgressRepository).save(any());
        verify(quizProgressRepository).save(any());
        assertThat(activeEnrollment.getProgressPercent()).isEqualByComparingTo("33.33");
    }

    @Test
    @DisplayName("P2-10: Phase 2 CertificateRenderConsumer chuyển pdf_status PENDING -> READY, lưu pdf_s3_key và phát Outbox CERTIFICATE_ISSUED kèm downloadUrl")
    void certificateRenderConsumer_Phase2RendersPdfAndEmitsCertificateIssued() throws Exception {
        UUID enrollmentId = UUID.randomUUID();
        UUID certificateUuid = UUID.randomUUID();

        Certificate pendingCert = Certificate.builder()
                .id(UUID.randomUUID())
                .certificateUuid(certificateUuid)
                .enrollmentId(enrollmentId)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .studentName("Nguyen Van A")
                .courseTitle("Java Spring Boot")
                .issuedAt(OffsetDateTime.now())
                .pdfStatus(CertificatePdfStatus.PENDING)
                .status(CertificateStatus.ACTIVE)
                .build();

        String rawJson = """
                {
                  "eventId": "%s",
                  "eventType": "COURSE_COMPLETED",
                  "producer": "enrollment-service",
                  "version": "1.0",
                  "payload": {
                    "enrollmentId": "%s",
                    "certificateUuid": "%s",
                    "studentEmail": "a@example.com"
                  }
                }
                """.formatted(UUID.randomUUID(), enrollmentId, certificateUuid);

        when(certificateRepository.findByCertificateUuid(certificateUuid)).thenReturn(Optional.of(pendingCert));
        when(certificateRepository.save(any(Certificate.class))).thenAnswer(inv -> inv.getArgument(0));

        RecordingCertificateStorageService storageService = new RecordingCertificateStorageService();
        CertificateRenderConsumer renderConsumer = new CertificateRenderConsumer(
                certificateRepository,
                outboxEventRepository,
                eventFactory,
                new CertificatePdfGenerator(),
                storageService,
                objectMapper
        );

        renderConsumer.handleCertificateRender(rawJson);

        assertThat(pendingCert.getPdfStatus()).isEqualTo(CertificatePdfStatus.READY);
        assertThat(pendingCert.getPdfS3Key()).isEqualTo("certificates/" + certificateUuid + ".pdf");
        assertThat(storageService.lastUploadedKey).isEqualTo("certificates/" + certificateUuid + ".pdf");
        assertThat(storageService.lastUploadedBytes).isNotEmpty();
        String rawPdfHeader = new String(storageService.lastUploadedBytes, java.nio.charset.StandardCharsets.US_ASCII);
        assertThat(rawPdfHeader).startsWith("%PDF-1.4");
        assertThat(rawPdfHeader.trim()).endsWith("%%EOF");
        try (org.apache.pdfbox.pdmodel.PDDocument pdfDoc = org.apache.pdfbox.pdmodel.PDDocument.load(storageService.lastUploadedBytes)) {
            String extractedText = new org.apache.pdfbox.text.PDFTextStripper().getText(pdfDoc)
                    .replaceAll("[\\u2010\\u2011\\u00AD\\-]", "-");
            assertThat(extractedText).contains("Nguyen Van A");
            assertThat(extractedText).contains("Java Spring Boot");
            assertThat(extractedText).contains(certificateUuid.toString());
        }

        ArgumentCaptor<OutboxEvent> outboxCaptor = ArgumentCaptor.forClass(OutboxEvent.class);
        verify(outboxEventRepository).save(outboxCaptor.capture());

        OutboxEvent issuedEvent = outboxCaptor.getValue();
        assertThat(issuedEvent.getEventType()).isEqualTo(EnrollmentEventFactory.EVENT_CERTIFICATE_ISSUED);
        JsonNode root = objectMapper.readTree(issuedEvent.getPayload());
        assertThat(root.get("eventType").asText()).isEqualTo("CERTIFICATE_ISSUED");
        assertThat(root.get("producer").asText()).isEqualTo("enrollment-service");
        assertThat(root.get("version").asText()).isEqualTo("1.0");
        JsonNode payload = root.get("payload");
        assertThat(payload.get("certificateUuid").asText()).isEqualTo(certificateUuid.toString());
        assertThat(payload.get("pdfS3Key").asText()).isEqualTo("certificates/" + certificateUuid + ".pdf");
        assertThat(payload.get("downloadUrl").asText()).contains(certificateUuid.toString());
        assertThat(payload.get("downloadEndpoint").asText()).contains(certificateUuid.toString());
        assertThat(payload.get("studentEmail").asText()).isEqualTo("a@example.com");

        // Idempotent: gọi lần 2 khi đã READY -> không save hay phát Outbox lần nữa
        renderConsumer.handleCertificateRender(rawJson);
        verify(outboxEventRepository).save(any(OutboxEvent.class)); // vẫn chỉ 1 lần
        verify(certificateRepository, never()).delete(any());
    }
}
