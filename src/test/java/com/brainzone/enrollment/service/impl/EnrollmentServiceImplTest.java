package com.brainzone.enrollment.service.impl;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;

import com.brainzone.enrollment.client.CourseClient;
import com.brainzone.enrollment.client.CourseGuardClient;
import com.brainzone.enrollment.service.CertificateStorageService;
import com.brainzone.enrollment.service.HeartbeatProgressBufferService;
import io.micrometer.core.instrument.MeterRegistry;
import org.springframework.data.redis.core.StringRedisTemplate;
import com.brainzone.enrollment.dto.internal.CourseMetadataResponse;
import com.brainzone.enrollment.dto.internal.CourseStructureResponse;
import com.brainzone.enrollment.dto.internal.LessonVideoUrlResponse;
import com.brainzone.enrollment.dto.request.HeartbeatRequest;
import com.brainzone.enrollment.dto.response.HeartbeatResponse;
import com.brainzone.enrollment.dto.response.LessonCompleteResponse;
import com.brainzone.enrollment.dto.response.MyEnrollmentItemResponse;
import com.brainzone.enrollment.dto.response.PlaybackSessionResponse;
import com.brainzone.enrollment.entity.Certificate;
import com.brainzone.enrollment.entity.Enrollment;
import com.brainzone.enrollment.entity.LessonProgress;
import com.brainzone.enrollment.entity.PlaybackSession;
import com.brainzone.enrollment.entity.QuizProgress;
import com.brainzone.enrollment.enums.CertificatePdfStatus;
import com.brainzone.enrollment.enums.CertificateStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import com.brainzone.enrollment.enums.EnrollmentStatus;
import com.brainzone.enrollment.enums.LessonProgressStatus;
import com.brainzone.enrollment.enums.LessonType;
import com.brainzone.enrollment.exception.EnrollmentErrorCode;
import com.brainzone.enrollment.exception.EnrollmentException;
import com.brainzone.enrollment.event.EnrollmentEventFactory;
import com.brainzone.enrollment.repository.CertificateRepository;
import com.brainzone.enrollment.repository.CourseCompletionRepository;
import com.brainzone.enrollment.repository.EnrollmentRepository;
import com.brainzone.enrollment.repository.LessonProgressRepository;
import com.brainzone.enrollment.repository.OutboxEventRepository;
import com.brainzone.enrollment.repository.QuizProgressRepository;
import com.brainzone.enrollment.service.EnrollmentService.EnrollmentResult;
import com.brainzone.enrollment.service.StreamMutexService;
import com.fasterxml.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class EnrollmentServiceImplTest {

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
    @Mock
    private OutboxEventRepository outboxEventRepository;
    @Mock
    private CourseClient courseClient;
    @Mock
    private TransactionOperations transactionOperations;

    private RecordingStreamMutexService streamMutexService;
    private EnrollmentServiceImpl service;

    static class RecordingStreamMutexService extends StreamMutexService {
        boolean acquireCalled;
        UUID nextSessionId = UUID.randomUUID();

        RecordingStreamMutexService() {
            super(null, null, (MeterRegistry) null);
        }

        @Override
        public PlaybackSession acquireSession(UUID studentId, UUID lessonId, String deviceId) {
            this.acquireCalled = true;
            return PlaybackSession.builder().sessionId(nextSessionId).build();
        }

        @Override
        public void processHeartbeat(UUID studentId, UUID lessonId, String deviceId, UUID sessionId) {
            // no-op for unit tests
        }
    }

    @BeforeEach
    void setUp() {
        ObjectMapper objectMapper = new ObjectMapper();
        objectMapper.findAndRegisterModules();
        streamMutexService = new RecordingStreamMutexService();
        service = new EnrollmentServiceImpl(
                enrollmentRepository,
                lessonProgressRepository,
                quizProgressRepository,
                streamMutexService,
                certificateRepository,
                null,
                objectMapper,
                new CourseGuardClient(courseClient),
                transactionOperations,
                new HeartbeatProgressBufferService((StringRedisTemplate) null),
                courseCompletionRepository,
                outboxEventRepository,
                new EnrollmentEventFactory(objectMapper),
                new CertificateStorageService((io.minio.MinioClient) null, "lms-attachments-private", 15)
        );
    }

    @SuppressWarnings("unchecked")
    private void stubPassThroughTransaction() {
        when(transactionOperations.execute(any(TransactionCallback.class)))
                .thenAnswer(invocation -> {
                    TransactionCallback<Object> callback = invocation.getArgument(0);
                    return callback.doInTransaction(new org.springframework.transaction.support.SimpleTransactionStatus());
                });
    }

    @Test
    @DisplayName("enrollCourse gọi CourseClient bên ngoài transaction (trước khi mở TransactionOperations)")
    void enrollCourse_CallsCourseClientOutsideTransaction() {
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID chapterId = UUID.randomUUID();
        UUID lessonId = UUID.randomUUID();
        UUID enrollmentId = UUID.randomUUID();

        stubPassThroughTransaction();
        when(enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId))
                .thenReturn(Optional.empty());

        CourseStructureResponse structure = new CourseStructureResponse(
                courseId,
                "Java Microservices",
                "SEQUENTIAL",
                1,
                1,
                300,
                List.of(new CourseStructureResponse.ChapterStructureResponse(
                        chapterId,
                        "Chapter 1",
                        1,
                        List.of(new CourseStructureResponse.LessonStructureResponse(
                                lessonId, "Lesson 1", "VIDEO", 1, 300, false
                        ))
                ))
        );
        when(courseClient.getCourseStructure(courseId)).thenReturn(structure);
        when(enrollmentRepository.saveAndFlush(any(Enrollment.class))).thenAnswer(inv -> {
            Enrollment e = inv.getArgument(0);
            e.setId(enrollmentId);
            return e;
        });

        EnrollmentResult result = service.enrollCourse(studentId, courseId);

        assertThat(result.isNewlyCreated()).isTrue();
        assertThat(result.data().getStatus()).isEqualTo(EnrollmentStatus.ACTIVE);

        InOrder order = inOrder(courseClient, transactionOperations, enrollmentRepository);
        order.verify(courseClient).getCourseStructure(courseId);
        order.verify(transactionOperations).execute(any());
        order.verify(enrollmentRepository).saveAndFlush(any(Enrollment.class));
    }

    @Test
    @DisplayName("enrollCourse tuyệt đối KHÔNG hạ trạng thái COMPLETED -> ACTIVE khi học viên gọi lại enroll")
    void enrollCourse_WhenCompleted_DoesNotDowngradeToActive() {
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        Enrollment completedEnrollment = Enrollment.builder()
                .id(UUID.randomUUID())
                .studentId(studentId)
                .courseId(courseId)
                .status(EnrollmentStatus.COMPLETED)
                .progressPercent(new BigDecimal("100.00"))
                .completedAt(OffsetDateTime.now().minusDays(2))
                .build();

        when(enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId))
                .thenReturn(Optional.of(completedEnrollment));

        EnrollmentResult result = service.enrollCourse(studentId, courseId);

        assertThat(result.isNewlyCreated()).isFalse();
        assertThat(result.data().getStatus()).isEqualTo(EnrollmentStatus.COMPLETED);
        assertThat(completedEnrollment.getStatus()).isEqualTo(EnrollmentStatus.COMPLETED);
        verify(enrollmentRepository, never()).save(any());
        verify(enrollmentRepository, never()).saveAndFlush(any());
        verify(courseClient, never()).getCourseStructure(any());
    }

    @Test
    @DisplayName("enrollCourse bắt DataIntegrityViolationException khi double-click race và trả idempotent 200 OK")
    void enrollCourse_WhenDataIntegrityViolation_ReturnsIdempotentExisting() {
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        Enrollment existingFromOtherThread = Enrollment.builder()
                .id(UUID.randomUUID())
                .studentId(studentId)
                .courseId(courseId)
                .status(EnrollmentStatus.ACTIVE)
                .progressPercent(BigDecimal.ZERO)
                .build();

        when(enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId))
                .thenReturn(Optional.empty())
                .thenReturn(Optional.of(existingFromOtherThread));
        when(courseClient.getCourseStructure(courseId)).thenReturn(null);
        when(transactionOperations.execute(any()))
                .thenThrow(new DataIntegrityViolationException("unique constraint idx_enrollments_student_course"));

        EnrollmentResult result = service.enrollCourse(studentId, courseId);

        assertThat(result.isNewlyCreated()).isFalse();
        assertThat(result.data().getEnrollmentId()).isEqualTo(existingFromOtherThread.getId());
    }

    @Test
    @DisplayName("enrollCourse bắt ObjectOptimisticLockingFailureException khi kích hoạt lại đồng thời và trả idempotent 200 OK")
    void enrollCourse_WhenOptimisticLockFailureOnReactivate_ReturnsIdempotentExisting() {
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        Enrollment cancelled = Enrollment.builder()
                .id(UUID.randomUUID())
                .studentId(studentId)
                .courseId(courseId)
                .status(EnrollmentStatus.CANCELLED)
                .build();
        Enrollment reactivatedByOtherThread = Enrollment.builder()
                .id(cancelled.getId())
                .studentId(studentId)
                .courseId(courseId)
                .status(EnrollmentStatus.ACTIVE)
                .build();

        when(enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId))
                .thenReturn(Optional.of(cancelled))
                .thenReturn(Optional.of(reactivatedByOtherThread));
        when(transactionOperations.execute(any()))
                .thenThrow(new ObjectOptimisticLockingFailureException(Enrollment.class, cancelled.getId()));

        EnrollmentResult result = service.enrollCourse(studentId, courseId);

        assertThat(result.isNewlyCreated()).isFalse();
        assertThat(result.data().getStatus()).isEqualTo(EnrollmentStatus.ACTIVE);
    }

    @Test
    @DisplayName("recalculateCourseProgress tính gộp cả lesson_progress VÀ quiz_progress, không COMPLETE nếu quiz chưa pass")
    void completeLesson_RecalculatesProgressWithLessonsAndQuizzes() {
        UUID studentId = UUID.randomUUID();
        UUID enrollmentId = UUID.randomUUID();
        UUID lessonId = UUID.randomUUID();

        Enrollment enrollment = Enrollment.builder()
                .id(enrollmentId)
                .studentId(studentId)
                .courseId(UUID.randomUUID())
                .status(EnrollmentStatus.ACTIVE)
                .isSequential(false)
                .progressPercent(BigDecimal.ZERO)
                .build();
        LessonProgress lp = LessonProgress.builder()
                .id(UUID.randomUUID())
                .enrollmentId(enrollmentId)
                .studentId(studentId)
                .lessonId(lessonId)
                .lessonOrder(2)
                .lessonType(LessonType.READING)
                .status(LessonProgressStatus.IN_PROGRESS)
                .build();

        when(lessonProgressRepository.findByStudentIdAndLessonId(studentId, lessonId))
                .thenReturn(Optional.of(lp));
        when(enrollmentRepository.findById(enrollmentId)).thenReturn(Optional.of(enrollment));
        when(lessonProgressRepository.countByEnrollmentId(enrollmentId)).thenReturn(2L);
        when(lessonProgressRepository.countByEnrollmentIdAndStatus(enrollmentId, LessonProgressStatus.COMPLETED))
                .thenReturn(2L);
        when(quizProgressRepository.countByEnrollmentId(enrollmentId)).thenReturn(2L);
        when(quizProgressRepository.countByEnrollmentIdAndPassedTrue(enrollmentId)).thenReturn(0L);
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(inv -> inv.getArgument(0));
        when(lessonProgressRepository.findFirstByEnrollmentIdAndLessonOrderGreaterThanOrderByLessonOrderAsc(enrollmentId, 2))
                .thenReturn(Optional.empty());

        LessonCompleteResponse response = service.completeLesson(studentId, lessonId);

        assertThat(response.getProgressPercent()).isEqualByComparingTo("50.00");
        assertThat(response.getIsCourseCompleted()).isFalse();
        assertThat(enrollment.getStatus()).isEqualTo(EnrollmentStatus.ACTIVE);
    }

    @Test
    @DisplayName("Anti-cheat Heartbeat chặn hành vi tua thẳng từ 0s lên 550s (90%) để gian lận hoàn thành bài học")
    void processHeartbeat_WhenStudentScrubsTo90Percent_RejectsCheatJump() {
        UUID studentId = UUID.randomUUID();
        UUID enrollmentId = UUID.randomUUID();
        UUID lessonId = UUID.randomUUID();
        UUID progressId = UUID.randomUUID();

        Enrollment enrollment = Enrollment.builder()
                .id(enrollmentId)
                .studentId(studentId)
                .status(EnrollmentStatus.ACTIVE)
                .isSequential(false)
                .build();
        LessonProgress lp = LessonProgress.builder()
                .id(progressId)
                .enrollmentId(enrollmentId)
                .studentId(studentId)
                .lessonId(lessonId)
                .lessonOrder(1)
                .status(LessonProgressStatus.NOT_STARTED)
                .lastPositionSeconds(0)
                .watchedSeconds(0)
                .durationSeconds(600)
                .build();

        HeartbeatRequest request = new HeartbeatRequest();
        request.setSessionId(UUID.randomUUID());
        request.setDeviceId("web-1");
        request.setCurrentPositionSeconds(550); // Tua thẳng qua mốc 90% (540s)
        request.setDurationSeconds(600);

        when(lessonProgressRepository.findByStudentIdAndLessonId(studentId, lessonId))
                .thenReturn(Optional.of(lp));
        when(enrollmentRepository.findById(enrollmentId)).thenReturn(Optional.of(enrollment));

        HeartbeatResponse response = service.processHeartbeat(studentId, lessonId, request);

        assertThat(response.getIsCompleted()).isFalse();
        ArgumentCaptor<Integer> watchedCaptor = ArgumentCaptor.forClass(Integer.class);
        ArgumentCaptor<Integer> posCaptor = ArgumentCaptor.forClass(Integer.class);
        verify(lessonProgressRepository).updateHeartbeatProgressMonotonic(
                eq(progressId),
                watchedCaptor.capture(),
                posCaptor.capture(),
                eq(600),
                any(OffsetDateTime.class)
        );
        assertThat(watchedCaptor.getValue()).isEqualTo(0);
        assertThat(posCaptor.getValue()).isEqualTo(550);
    }

    @Test
    @DisplayName("Heartbeat hợp lệ (+10s) tích lũy watchedSeconds qua monotonic SQL GREATEST và hoàn thành khi đạt >= 90%")
    void processHeartbeat_WhenLegitimateIncrementReaches90Percent_CompletesLesson() {
        UUID studentId = UUID.randomUUID();
        UUID enrollmentId = UUID.randomUUID();
        UUID lessonId = UUID.randomUUID();
        UUID progressId = UUID.randomUUID();

        Enrollment enrollment = Enrollment.builder()
                .id(enrollmentId)
                .studentId(studentId)
                .status(EnrollmentStatus.ACTIVE)
                .isSequential(false)
                .build();
        LessonProgress lp = LessonProgress.builder()
                .id(progressId)
                .enrollmentId(enrollmentId)
                .studentId(studentId)
                .lessonId(lessonId)
                .lessonOrder(1)
                .status(LessonProgressStatus.IN_PROGRESS)
                .lastPositionSeconds(80)
                .watchedSeconds(80)
                .durationSeconds(100)
                .build();

        HeartbeatRequest request = new HeartbeatRequest();
        request.setSessionId(UUID.randomUUID());
        request.setDeviceId("web-1");
        request.setCurrentPositionSeconds(90);
        request.setDurationSeconds(100);

        when(lessonProgressRepository.findByStudentIdAndLessonId(studentId, lessonId))
                .thenReturn(Optional.of(lp));
        when(enrollmentRepository.findById(enrollmentId)).thenReturn(Optional.of(enrollment));
        when(lessonProgressRepository.countByEnrollmentId(enrollmentId)).thenReturn(1L);
        when(lessonProgressRepository.countByEnrollmentIdAndStatus(enrollmentId, LessonProgressStatus.COMPLETED))
                .thenReturn(1L);
        when(quizProgressRepository.countByEnrollmentId(enrollmentId)).thenReturn(0L);
        when(quizProgressRepository.countByEnrollmentIdAndPassedTrue(enrollmentId)).thenReturn(0L);
        when(enrollmentRepository.save(any(Enrollment.class))).thenAnswer(inv -> inv.getArgument(0));
        when(courseCompletionRepository.findByEnrollmentId(enrollmentId)).thenReturn(Optional.empty());
        when(certificateRepository.findByEnrollmentId(enrollmentId)).thenReturn(Optional.empty());
        when(certificateRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        HeartbeatResponse response = service.processHeartbeat(studentId, lessonId, request);

        assertThat(response.getIsCompleted()).isTrue();
        verify(lessonProgressRepository).updateHeartbeatProgressMonotonic(
                eq(progressId),
                eq(90),
                eq(90),
                eq(100),
                any(OffsetDateTime.class)
        );
        assertThat(enrollment.getStatus()).isEqualTo(EnrollmentStatus.COMPLETED);
    }

    @Test
    @DisplayName("Sequential Lock chặn createPlaybackSession trả 403 LESSON_LOCKED khi bài học trước chưa hoàn thành")
    void createPlaybackSession_WhenPreviousLessonIncomplete_ThrowsLessonLocked() {
        UUID studentId = UUID.randomUUID();
        UUID enrollmentId = UUID.randomUUID();
        UUID lessonId = UUID.randomUUID();

        Enrollment enrollment = Enrollment.builder()
                .id(enrollmentId)
                .studentId(studentId)
                .status(EnrollmentStatus.ACTIVE)
                .isSequential(true)
                .build();
        LessonProgress lp = LessonProgress.builder()
                .id(UUID.randomUUID())
                .enrollmentId(enrollmentId)
                .studentId(studentId)
                .lessonId(lessonId)
                .lessonOrder(2)
                .build();

        when(lessonProgressRepository.findByStudentIdAndLessonId(studentId, lessonId))
                .thenReturn(Optional.of(lp));
        when(enrollmentRepository.findById(enrollmentId)).thenReturn(Optional.of(enrollment));
        when(lessonProgressRepository.existsByEnrollmentIdAndLessonOrderLessThanAndStatusNot(
                enrollmentId, 2, LessonProgressStatus.COMPLETED))
                .thenReturn(true);

        assertThatThrownBy(() -> service.createPlaybackSession(studentId, lessonId, "web-1"))
                .isInstanceOf(EnrollmentException.class)
                .satisfies(ex -> assertThat(((EnrollmentException) ex).getErrorCode())
                        .isEqualTo(EnrollmentErrorCode.LESSON_LOCKED.name()));

        assertThat(streamMutexService.acquireCalled).isFalse();
        verify(courseClient, never()).getLessonVideoUrl(any());
    }

    @Test
    @DisplayName("Sequential Lock chặn completeLesson trả 403 LESSON_LOCKED khi quiz đứng trước chưa đạt")
    void completeLesson_WhenPreviousQuizNotPassed_ThrowsLessonLocked() {
        UUID studentId = UUID.randomUUID();
        UUID enrollmentId = UUID.randomUUID();
        UUID lessonId = UUID.randomUUID();

        Enrollment enrollment = Enrollment.builder()
                .id(enrollmentId)
                .studentId(studentId)
                .status(EnrollmentStatus.ACTIVE)
                .isSequential(true)
                .build();
        LessonProgress lp = LessonProgress.builder()
                .id(UUID.randomUUID())
                .enrollmentId(enrollmentId)
                .studentId(studentId)
                .lessonId(lessonId)
                .lessonOrder(3)
                .build();

        when(lessonProgressRepository.findByStudentIdAndLessonId(studentId, lessonId))
                .thenReturn(Optional.of(lp));
        when(enrollmentRepository.findById(enrollmentId)).thenReturn(Optional.of(enrollment));
        when(lessonProgressRepository.existsByEnrollmentIdAndLessonOrderLessThanAndStatusNot(
                enrollmentId, 3, LessonProgressStatus.COMPLETED))
                .thenReturn(false);
        when(quizProgressRepository.existsByEnrollmentIdAndItemOrderLessThanAndPassedFalse(enrollmentId, 3))
                .thenReturn(true);

        assertThatThrownBy(() -> service.completeLesson(studentId, lessonId))
                .isInstanceOf(EnrollmentException.class)
                .satisfies(ex -> assertThat(((EnrollmentException) ex).getErrorCode())
                        .isEqualTo(EnrollmentErrorCode.LESSON_LOCKED.name()));

        verify(lessonProgressRepository, never()).save(any());
    }

    @Test
    @DisplayName("createPlaybackSession thành công khi tất cả bài học & quiz đứng trước đã hoàn thành")
    void createPlaybackSession_WhenSequentialUnlocked_Succeeds() {
        UUID studentId = UUID.randomUUID();
        UUID enrollmentId = UUID.randomUUID();
        UUID lessonId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();

        Enrollment enrollment = Enrollment.builder()
                .id(enrollmentId)
                .studentId(studentId)
                .status(EnrollmentStatus.ACTIVE)
                .isSequential(true)
                .build();
        LessonProgress lp = LessonProgress.builder()
                .id(UUID.randomUUID())
                .enrollmentId(enrollmentId)
                .studentId(studentId)
                .lessonId(lessonId)
                .lessonOrder(2)
                .lastPositionSeconds(15)
                .durationSeconds(300)
                .build();

        when(lessonProgressRepository.findByStudentIdAndLessonId(studentId, lessonId))
                .thenReturn(Optional.of(lp));
        when(enrollmentRepository.findById(enrollmentId)).thenReturn(Optional.of(enrollment));
        when(lessonProgressRepository.existsByEnrollmentIdAndLessonOrderLessThanAndStatusNot(
                enrollmentId, 2, LessonProgressStatus.COMPLETED))
                .thenReturn(false);
        when(quizProgressRepository.existsByEnrollmentIdAndItemOrderLessThanAndPassedFalse(enrollmentId, 2))
                .thenReturn(false);
        streamMutexService.nextSessionId = sessionId;
        when(courseClient.getLessonVideoUrl(lessonId))
                .thenReturn(new LessonVideoUrlResponse(lessonId, "https://minio.local/v.mp4", "MINIO", 2100L, 300));

        PlaybackSessionResponse response = service.createPlaybackSession(studentId, lessonId, "web-1");

        assertThat(response.getSessionId()).isEqualTo(sessionId);
        assertThat(response.getLastStopPosition()).isEqualTo(15);
    }

    @Test
    @DisplayName("enrollCourse khởi tạo cả quiz_progress với passed=false và itemOrder nối tiếp bài học trong chapter")
    void enrollCourse_InitializesQuizProgressWithSequentialItemOrder() {
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID chapter1Id = UUID.randomUUID();
        UUID chapter2Id = UUID.randomUUID();
        UUID lesson1Id = UUID.randomUUID();
        UUID lesson2Id = UUID.randomUUID();
        UUID quiz1Id = UUID.randomUUID();
        UUID enrollmentId = UUID.randomUUID();

        stubPassThroughTransaction();
        when(enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId))
                .thenReturn(Optional.empty());

        CourseStructureResponse structure = new CourseStructureResponse(
                courseId,
                "System Design",
                "SEQUENTIAL",
                2,
                2,
                600,
                List.of(
                        new CourseStructureResponse.ChapterStructureResponse(
                                chapter1Id,
                                "Chapter 1",
                                1,
                                List.of(new CourseStructureResponse.LessonStructureResponse(
                                        lesson1Id, "Lesson 1", "VIDEO", 1, 300, false
                                )),
                                List.of(new CourseStructureResponse.QuizStructureResponse(
                                        quiz1Id, "Quiz 1", "PUBLISHED", 15, 5
                                ))
                        ),
                        new CourseStructureResponse.ChapterStructureResponse(
                                chapter2Id,
                                "Chapter 2",
                                2,
                                List.of(new CourseStructureResponse.LessonStructureResponse(
                                        lesson2Id, "Lesson 2", "READING", 1, 300, false
                                )),
                                List.of()
                        )
                )
        );
        when(courseClient.getCourseStructure(courseId)).thenReturn(structure);
        when(enrollmentRepository.saveAndFlush(any(Enrollment.class))).thenAnswer(inv -> {
            Enrollment e = inv.getArgument(0);
            e.setId(enrollmentId);
            return e;
        });

        service.enrollCourse(studentId, courseId);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<LessonProgress>> lessonCaptor = ArgumentCaptor.forClass(List.class);
        verify(lessonProgressRepository).saveAll(lessonCaptor.capture());
        List<LessonProgress> savedLessons = lessonCaptor.getValue();
        assertThat(savedLessons).hasSize(2);
        assertThat(savedLessons.get(0).getLessonOrder()).isEqualTo(1);
        assertThat(savedLessons.get(1).getLessonOrder()).isEqualTo(3);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<QuizProgress>> quizCaptor = ArgumentCaptor.forClass(List.class);
        verify(quizProgressRepository).saveAll(quizCaptor.capture());
        List<QuizProgress> savedQuizzes = quizCaptor.getValue();
        assertThat(savedQuizzes).hasSize(1);
        QuizProgress qp = savedQuizzes.get(0);
        assertThat(qp.getEnrollmentId()).isEqualTo(enrollmentId);
        assertThat(qp.getChapterId()).isEqualTo(chapter1Id);
        assertThat(qp.getQuizId()).isEqualTo(quiz1Id);
        assertThat(qp.getItemOrder()).isEqualTo(2);
        assertThat(qp.getPassed()).isFalse();
        assertThat(qp.getAttemptCount()).isZero();
    }

    @Test
    @DisplayName("getMyEnrollments trả kèm certificateUuid, certificate info và courseTitle thật")
    void getMyEnrollments_IncludesRealCertificateAndCourseTitle() {
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID enrollmentId = UUID.randomUUID();
        UUID certUuid = UUID.randomUUID();

        Enrollment completed = Enrollment.builder()
                .id(enrollmentId)
                .studentId(studentId)
                .courseId(courseId)
                .status(EnrollmentStatus.COMPLETED)
                .progressPercent(new BigDecimal("100.00"))
                .build();
        Page<Enrollment> page = new PageImpl<>(List.of(completed));
        when(enrollmentRepository.findByStudentId(eq(studentId), any(PageRequest.class))).thenReturn(page);

        Certificate cert = Certificate.builder()
                .certificateUuid(certUuid)
                .enrollmentId(enrollmentId)
                .studentId(studentId)
                .courseId(courseId)
                .studentName("Nguyen Van A")
                .courseTitle("System Design")
                .issuedAt(OffsetDateTime.now())
                .pdfStatus(CertificatePdfStatus.READY)
                .status(CertificateStatus.ACTIVE)
                .build();
        when(certificateRepository.findByEnrollmentIdIn(List.of(enrollmentId))).thenReturn(List.of(cert));
        when(lessonProgressRepository.findFirstByEnrollmentIdAndStatusOrderByUpdatedAtDesc(eq(enrollmentId), any()))
                .thenReturn(Optional.empty());
        when(courseClient.getCourseMetadata(courseId))
                .thenReturn(new CourseMetadataResponse(courseId, UUID.randomUUID(), "System Design Mastery", 12, 7200));

        Page<MyEnrollmentItemResponse> result = service.getMyEnrollments(studentId, null, PageRequest.of(0, 10));

        assertThat(result.getContent()).hasSize(1);
        MyEnrollmentItemResponse item = result.getContent().get(0);
        assertThat(item.getCourseTitle()).isEqualTo("System Design Mastery");
        assertThat(item.getCertificateUuid()).isEqualTo(certUuid);
        assertThat(item.getCertificate()).isNotNull();
        assertThat(item.getCertificate().getCertificateUuid()).isEqualTo(certUuid);
        assertThat(item.getCertificate().getDownloadUrl()).contains(certUuid.toString());
    }

    @Test
    @DisplayName("downloadCertificatePdf tạo PDF hợp lệ ngay cả khi MinIO fallback")
    void downloadCertificatePdf_GeneratesValidPdfBytes() {
        UUID certUuid = UUID.randomUUID();
        Certificate cert = Certificate.builder()
                .certificateUuid(certUuid)
                .studentId(UUID.randomUUID())
                .courseId(UUID.randomUUID())
                .studentName("Tran Van B")
                .courseTitle("Microservices Architecture")
                .issuedAt(OffsetDateTime.now())
                .pdfStatus(CertificatePdfStatus.READY)
                .pdfS3Key("certificates/" + certUuid + ".pdf")
                .build();
        when(certificateRepository.findByCertificateUuid(certUuid)).thenReturn(Optional.of(cert));

        byte[] pdfBytes = service.downloadCertificatePdf(certUuid);

        assertThat(pdfBytes).isNotEmpty();
        assertThat(new String(pdfBytes, 0, 5, java.nio.charset.StandardCharsets.US_ASCII)).isEqualTo("%PDF-");
    }
}
