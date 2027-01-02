package com.brainzone.enrollment.service.impl;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionOperations;

import com.brainzone.enrollment.client.AuthClient;
import com.brainzone.enrollment.client.CourseGuardClient;
import com.brainzone.enrollment.service.CertificatePdfGenerator;
import com.brainzone.enrollment.service.HeartbeatProgressBufferService;
import com.brainzone.enrollment.dto.internal.AuthUserSummary;
import com.brainzone.enrollment.dto.internal.CourseMetadataResponse;
import com.brainzone.enrollment.dto.internal.CourseStructureResponse;
import com.brainzone.enrollment.dto.internal.LessonVideoUrlResponse;
import com.brainzone.enrollment.dto.response.AdminEnrollmentMetricsResponse;
import com.brainzone.enrollment.dto.response.ApiResponse;
import com.brainzone.enrollment.dto.response.EnrollmentResponse;
import com.brainzone.enrollment.entity.Certificate;
import com.brainzone.enrollment.entity.CourseCompletion;
import com.brainzone.enrollment.entity.Enrollment;
import com.brainzone.enrollment.enums.CertificatePdfStatus;
import com.brainzone.enrollment.enums.CertificateStatus;
import com.brainzone.enrollment.enums.EnrollmentStatus;
import com.brainzone.enrollment.event.EnrollmentEventFactory;
import com.brainzone.enrollment.repository.CertificateRepository;
import com.brainzone.enrollment.repository.CourseCompletionRepository;
import com.brainzone.enrollment.repository.EnrollmentRepository;
import com.brainzone.enrollment.repository.OutboxEventRepository;
import com.brainzone.enrollment.service.CertificateStorageService;
import com.brainzone.enrollment.service.EnrollmentService;
import com.brainzone.enrollment.dto.response.CertificateResponse;
import com.brainzone.enrollment.dto.response.CourseEnrollmentStatusResponse;
import com.brainzone.enrollment.dto.response.CourseMetricsResponse;
import com.brainzone.enrollment.repository.LessonProgressRepository;
import com.brainzone.enrollment.repository.QuizProgressRepository;
import com.brainzone.enrollment.entity.LessonProgress;
import com.brainzone.enrollment.entity.QuizProgress;
import com.brainzone.enrollment.enums.LessonProgressStatus;
import com.brainzone.enrollment.dto.response.CourseProgressResponse;
import com.brainzone.enrollment.dto.response.EnrollmentCheckResponse;
import com.brainzone.enrollment.dto.response.LessonProgressItemResponse;
import com.brainzone.enrollment.dto.response.MyEnrollmentItemResponse;
import com.brainzone.enrollment.dto.response.QuizProgressItemResponse;
import com.brainzone.enrollment.exception.EnrollmentErrorCode;
import com.brainzone.enrollment.exception.EnrollmentException;
import com.brainzone.enrollment.service.StreamMutexService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.brainzone.enrollment.entity.PlaybackSession;
import com.brainzone.enrollment.dto.response.PlaybackSessionResponse;
import com.brainzone.enrollment.dto.request.HeartbeatRequest;
import com.brainzone.enrollment.dto.response.HeartbeatResponse;
import com.brainzone.enrollment.dto.response.LessonCompleteResponse;
import com.brainzone.enrollment.enums.LessonType;
import com.brainzone.enrollment.dto.request.OfflineProgressSyncRequest;
import com.brainzone.enrollment.dto.response.OfflineProgressSyncResponse;
import com.brainzone.enrollment.dto.response.PlatformMetricsResponse;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@RequiredArgsConstructor
@Slf4j
public class EnrollmentServiceImpl implements EnrollmentService {
    private static final int HEARTBEAT_INTERVAL_SECONDS = 10;
    private static final int MAX_HEARTBEAT_INCREMENT_SECONDS = 25;
    private static final double VIDEO_COMPLETION_THRESHOLD = 0.9;

    private final EnrollmentRepository enrollmentRepository;
    private final LessonProgressRepository lessonProgressRepository;
    private final QuizProgressRepository quizProgressRepository;
    private final StreamMutexService streamMutexService;
    private final CertificateRepository certificateRepository;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final CourseGuardClient courseGuardClient;
    private final TransactionOperations transactionOperations;
    private final HeartbeatProgressBufferService heartbeatProgressBufferService;
    private final CourseCompletionRepository courseCompletionRepository;
    private final OutboxEventRepository outboxEventRepository;
    private final EnrollmentEventFactory enrollmentEventFactory;
    private final CertificateStorageService certificateStorageService;

    @Autowired(required = false)
    private AuthClient authClient;

    @Autowired(required = false)
    private CertificatePdfGenerator certificatePdfGenerator;

    @Override
    public EnrollmentResult enrollCourse(UUID studentId, UUID courseId) {
        log.info("Processing enrollment: studentId={}, courseId={}", studentId, courseId);

        // 1. Kiểm tra tính Idempotent bên ngoài Transaction trước khi gọi mạng sang Course Service
        Optional<Enrollment> existingOpt = enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId);
        if (existingOpt.isPresent()) {
            return handleExistingEnrollment(existingOpt.get(), studentId, courseId);
        }

        // 2. Lấy cấu trúc khóa học thật từ course-service qua Resilience4j + OpenFeign (NGOÀI @Transactional để không giữ HikariCP connection)
        CourseStructureResponse structure = courseGuardClient.getCourseStructure(courseId);
        boolean isSequential = structure != null && "SEQUENTIAL".equalsIgnoreCase(structure.learningMode());

        // 3. Mở Transaction ngắn để lưu Enrollment và khởi tạo khung tiến độ
        try {
            Enrollment saved = transactionOperations.execute(status -> {
                // Double-check trong transaction để tránh race window
                Optional<Enrollment> innerExisting = enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId);
                if (innerExisting.isPresent()) {
                    return null;
                }

                // TODO (RabbitMQ Outbox): Ghi outbox_events sự kiện "ENROLLMENT_CREATED"
                Enrollment newEnrollment = Enrollment.builder()
                        .studentId(studentId)
                        .courseId(courseId)
                        .status(EnrollmentStatus.ACTIVE)
                        .progressPercent(BigDecimal.ZERO)
                        .isSequential(isSequential)
                        .lastAccessedAt(OffsetDateTime.now())
                        .build();

                Enrollment persisted = enrollmentRepository.saveAndFlush(newEnrollment);

                // Khởi tạo sẵn lesson_progress và quiz_progress từ đề cương thật của course-service
                if (structure != null && structure.chapters() != null) {
                    List<LessonProgress> initialProgress = new java.util.ArrayList<>();
                    List<QuizProgress> initialQuizProgress = new java.util.ArrayList<>();
                    int globalOrder = 1;
                    for (CourseStructureResponse.ChapterStructureResponse chapter : structure.chapters()) {
                        if (chapter.lessons() != null) {
                            for (CourseStructureResponse.LessonStructureResponse lesson : chapter.lessons()) {
                                LessonType mappedType = "VIDEO".equalsIgnoreCase(lesson.lessonType())
                                        ? LessonType.VIDEO
                                        : LessonType.READING;
                                initialProgress.add(LessonProgress.builder()
                                        .enrollmentId(persisted.getId())
                                        .studentId(studentId)
                                        .courseId(courseId)
                                        .chapterId(chapter.chapterId())
                                        .lessonId(lesson.lessonId())
                                        .lessonOrder(globalOrder++)
                                        .lessonType(mappedType)
                                        .status(LessonProgressStatus.NOT_STARTED)
                                        .durationSeconds(lesson.durationSeconds() != null ? lesson.durationSeconds() : 0)
                                        .build());
                            }
                        }
                        if (chapter.quizzes() != null) {
                            for (CourseStructureResponse.QuizStructureResponse quiz : chapter.quizzes()) {
                                if (quiz.quizId() == null) {
                                    continue;
                                }
                                initialQuizProgress.add(QuizProgress.builder()
                                        .enrollmentId(persisted.getId())
                                        .studentId(studentId)
                                        .courseId(courseId)
                                        .chapterId(chapter.chapterId())
                                        .quizId(quiz.quizId())
                                        .itemOrder(globalOrder++)
                                        .bestScore(BigDecimal.ZERO)
                                        .passed(false)
                                        .attemptCount(0)
                                        .build());
                            }
                        }
                    }
                    if (!initialProgress.isEmpty()) {
                        lessonProgressRepository.saveAll(initialProgress);
                    }
                    if (!initialQuizProgress.isEmpty()) {
                        quizProgressRepository.saveAll(initialQuizProgress);
                    }
                }

                // Ghi Transactional Outbox sự kiện ENROLLMENT_CREATED trong cùng transaction (ADR-002)
                outboxEventRepository.save(enrollmentEventFactory.createEnrollmentCreatedEvent(persisted));

                return persisted;
            });

            if (saved == null) {
                return resolveIdempotentEnrollmentAfterRace(studentId, courseId);
            }

            log.info("New enrollment created successfully! enrollmentId={}", saved.getId());
            return new EnrollmentResult(EnrollmentResponse.fromEntity(saved), true); // isNewlyCreated = true
        } catch (DataIntegrityViolationException | ObjectOptimisticLockingFailureException ex) {
            log.warn("Concurrent enrollment race detected for studentId={}, courseId={}: {}",
                    studentId, courseId, ex.getMessage());
            return resolveIdempotentEnrollmentAfterRace(studentId, courseId);
        }
    }

    private EnrollmentResult handleExistingEnrollment(Enrollment existing, UUID studentId, UUID courseId) {
        if (existing.getStatus() == EnrollmentStatus.ACTIVE) {
            log.info("Student already has ACTIVE enrollment. Returning existing record.");
            return new EnrollmentResult(EnrollmentResponse.fromEntity(existing), false);
        }

        if (existing.getStatus() == EnrollmentStatus.COMPLETED) {
            // Bất biến miền: Tuyệt đối KHÔNG hạ trạng thái COMPLETED -> ACTIVE khi học viên gọi lại enroll
            log.info("Student already COMPLETED course. Preserving COMPLETED status without downgrade.");
            return new EnrollmentResult(EnrollmentResponse.fromEntity(existing), false);
        }

        // Chỉ kích hoạt lại nếu trạng thái trước đó là CANCELLED
        try {
            Enrollment reactivated = transactionOperations.execute(status -> {
                Enrollment current = enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId)
                        .orElse(existing);
                if (current.getStatus() == EnrollmentStatus.CANCELLED) {
                    current.setStatus(EnrollmentStatus.ACTIVE);
                    current.setLastAccessedAt(OffsetDateTime.now());
                    return enrollmentRepository.saveAndFlush(current);
                }
                return current;
            });
            return new EnrollmentResult(EnrollmentResponse.fromEntity(reactivated), false);
        } catch (DataIntegrityViolationException | ObjectOptimisticLockingFailureException ex) {
            log.warn("Concurrent reactivation race detected for studentId={}, courseId={}: {}",
                    studentId, courseId, ex.getMessage());
            return resolveIdempotentEnrollmentAfterRace(studentId, courseId);
        }
    }

    private EnrollmentResult resolveIdempotentEnrollmentAfterRace(UUID studentId, UUID courseId) {
        return enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId)
                .map(existing -> new EnrollmentResult(EnrollmentResponse.fromEntity(existing), false))
                .orElseThrow(() -> new EnrollmentException(EnrollmentErrorCode.ALREADY_ENROLLED));
    }

    @Override
    @Transactional(readOnly = true)
    public CourseEnrollmentStatusResponse getEnrollmentStatus(UUID studentId, UUID courseId) {
        log.info("Checking enrollment status: studentId={}, courseId={}", studentId, courseId);

        if (studentId == null) {
            return CourseEnrollmentStatusResponse.notEnrolled(courseId);
        }

        //Tìm trong CSDL: có thì map sang fromEntity, không có thì trả về notEnrolled
        return enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId)
                .map(CourseEnrollmentStatusResponse::fromEntity)
                .orElseGet(() -> CourseEnrollmentStatusResponse.notEnrolled(courseId));
    }

    @Override
    @Transactional(readOnly = true)
    public CourseProgressResponse getCourseProgress(UUID studentId, UUID courseId) {
        log.info("Fetching course progress: studentId={}, courseId={}", studentId, courseId);

        //1. Kiểm tra quyền ghi danh
        Enrollment enrollment = enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId)
                .filter(e -> e.getStatus() == EnrollmentStatus.ACTIVE || e.getStatus() == EnrollmentStatus.COMPLETED)
                .orElseThrow(() -> new EnrollmentException(EnrollmentErrorCode.NOT_ENROLLED));

        //2. Lấy danh sách tiến độ từ CSDL
        List<LessonProgress> lessonList = lessonProgressRepository.findByEnrollmentIdOrderByLessonOrderAsc(enrollment.getId());
        List<QuizProgress> quizList = quizProgressRepository.findByEnrollmentIdOrderByItemOrderAsc(enrollment.getId());

        //3. Tìm bài học dang dở gần nhất
        UUID lastAccessedLessonId = lessonProgressRepository
                .findFirstByEnrollmentIdAndStatusOrderByUpdatedAtDesc(enrollment.getId(), LessonProgressStatus.IN_PROGRESS)
                .map(LessonProgress::getLessonId)
                .orElseGet(() -> lessonList.isEmpty() ? null : lessonList.get(0).getLessonId());

        //4. Thuật toán tình cờ mở khóa tuần tự
        boolean isSequential = Boolean.TRUE.equals(enrollment.getIsSequential());

        //Tạo helper record để sắp xếp chung bài học và quiz theo thứ tự toàn cục (order)
        record ProgressItem(Integer order, boolean isLesson, Object entity, boolean isCompleted) {}

        List<ProgressItem> unifiedItems = new java.util.ArrayList<>();
        for (LessonProgress lp : lessonList) {
            boolean completed = lp.getStatus() == LessonProgressStatus.COMPLETED;
            unifiedItems.add(new ProgressItem(lp.getLessonOrder(), true, lp, completed));
        }

        for (QuizProgress qp : quizList) {
            boolean completed = Boolean.TRUE.equals(qp.getPassed());
            unifiedItems.add(new ProgressItem(qp.getItemOrder(), false, qp, completed));
        }

        unifiedItems.sort(java.util.Comparator.comparing(ProgressItem::order));

        //Duyệt qua chuỗi bài học: bài đầu tiên luôn mở; bài sau chỉ mở nếu bài trước đã hoàn thành
        java.util.Map<UUID, Boolean> unlockMap = new java.util.HashMap<>();
        boolean previousCompleted = true;

        for (ProgressItem item : unifiedItems) {
            boolean unlocked;
            if (!isSequential) {
                unlocked = true; //Mode tự do
            } else {
                unlocked = previousCompleted; //Tuần tự;
                previousCompleted = previousCompleted && item.isCompleted();
            }

            if (item.isLesson()){
                unlockMap.put(((LessonProgress) item.entity()).getId(), unlocked);
            } else {
                unlockMap.put(((QuizProgress) item.entity()).getId(), unlocked);
            }
        }

        //5. Map sang DTO phản hồi
        List<LessonProgressItemResponse> lessonResponses = lessonList.stream()
                .map(lp -> LessonProgressItemResponse.fromEntity(lp, unlockMap.getOrDefault(lp.getId(), true)))
                .toList();

        List<QuizProgressItemResponse> quizResponses = quizList.stream()
                .map(qp -> QuizProgressItemResponse.fromEntity(qp, unlockMap.getOrDefault(qp.getId(), true)))
                .toList();
        
        return CourseProgressResponse.builder()
                .enrollmentId(enrollment.getId())
                .courseId(enrollment.getCourseId())
                .status(enrollment.getStatus())
                .isSequential(enrollment.getIsSequential())
                .progressPercent(enrollment.getProgressPercent())
                .enrolledAt(enrollment.getCreatedAt())
                .lastAccessedAt(enrollment.getLastAccessedAt())
                .lastAccessedLessonId(lastAccessedLessonId)
                .lessons(lessonResponses)
                .quizzes(quizResponses)
                .build();
    }

    @Override
    public PlaybackSessionResponse createPlaybackSession(UUID studentId, UUID lessonId, String deviceId) {
        log.info("Creating playback session: studentId={}, lessonId={}, deviceId={}", studentId, lessonId, deviceId);

        // 1. Học viên đã có mục tiến độ bài học chưa?
        // TODO (OpenFeign): Nếu chưa có tiến độ (chưa ghi danh), sau này gọi courseClient.checkFreePreview(lessonId).
        // Nếu bài cho xem thử thì vẫn cho qua và set cờ isFreePreview = true!
        LessonProgress lessonProgress = lessonProgressRepository.findByStudentIdAndLessonId(studentId, lessonId)
                .orElseThrow(() -> new EnrollmentException(EnrollmentErrorCode.NOT_ENROLLED));

        // 2. Thẩm định Sequential Lock (trả 403 LESSON_LOCKED nếu bài học/quiz trước chưa hoàn thành)
        assertLessonUnlocked(lessonProgress);

        // 3. Chiếm quyền phát độc quyền trên Redis Mutex
        PlaybackSession session = streamMutexService.acquireSession(studentId, lessonId, deviceId);

        // 4. Lấy Pre-signed URL video thật từ course-service qua Resilience4j + OpenFeign (NGOÀI transaction)
        LessonVideoUrlResponse videoData = courseGuardClient.getLessonVideoUrl(lessonId);

        // 5. Trả về thông tin phát kèm mốc dừng lần trước (lastPositionSeconds) để tua video
        return PlaybackSessionResponse.builder()
                .lessonId(lessonId)
                .sessionId(session.getSessionId())
                .videoSourceType(videoData.videoSourceType())
                .playbackUrl(videoData.videoUrl())
                .lastStopPosition(lessonProgress.getLastPositionSeconds())
                .durationSeconds(videoData.durationSeconds() != null ? videoData.durationSeconds() : lessonProgress.getDurationSeconds())
                .heartbeatIntervalSeconds(HEARTBEAT_INTERVAL_SECONDS)
                .isFreePreview(false)
                .build();
    }

    @Override
    @Transactional
    public HeartbeatResponse processHeartbeat(UUID studentId, UUID lessonId, HeartbeatRequest request) {
        log.debug("Processing heartbeat: studentId={}, lessonId={}, pos={}",
                studentId, lessonId, request.getCurrentPositionSeconds());

        // 1. Gia hạn Redis Mutex & Phát hiện xung đột bị máy khác chiếm quyền
        // Nếu sessionId/deviceId không khớp, StreamMutexService sẽ tự động quăng 409 STREAM_TAKEN_OVER!
        streamMutexService.processHeartbeat(studentId, lessonId, request.getDeviceId(), request.getSessionId());

        // 2. Lấy bản ghi tiến độ bài học của học viên & thẩm định Sequential Lock
        LessonProgress lessonProgress = lessonProgressRepository.findByStudentIdAndLessonId(studentId, lessonId)
                .orElseThrow(() -> new EnrollmentException(EnrollmentErrorCode.NOT_ENROLLED));
        assertLessonUnlocked(lessonProgress);

        // 3. Anti-cheat: Ưu tiên thời lượng chuẩn từ server, kết hợp Redis buffer mới nhất để chặn tua nhảy vượt ngưỡng
        Optional<HeartbeatProgressBufferService.BufferedProgress> bufferedOpt =
                heartbeatProgressBufferService.readBuffer(studentId, lessonId);

        int serverDuration = lessonProgress.getDurationSeconds() != null ? lessonProgress.getDurationSeconds() : 0;
        int requestDuration = request.getDurationSeconds() != null ? request.getDurationSeconds() : 0;
        int effectiveDuration = serverDuration > 0 ? serverDuration : requestDuration;

        int rawPosition = request.getCurrentPositionSeconds() != null ? request.getCurrentPositionSeconds() : 0;
        int clampedPosition = effectiveDuration > 0
                ? Math.min(Math.max(rawPosition, 0), effectiveDuration)
                : Math.max(rawPosition, 0);

        int dbPos = lessonProgress.getLastPositionSeconds() != null ? lessonProgress.getLastPositionSeconds() : 0;
        int dbWatched = lessonProgress.getWatchedSeconds() != null ? lessonProgress.getWatchedSeconds() : 0;
        int previousPosition = bufferedOpt.map(HeartbeatProgressBufferService.BufferedProgress::currentPosition).orElse(dbPos);
        int previousWatched = Math.max(dbWatched, bufferedOpt.map(HeartbeatProgressBufferService.BufferedProgress::watchedSeconds).orElse(0));
        int delta = clampedPosition - previousPosition;

        int validIncrement = 0;
        if (delta > 0 && delta <= MAX_HEARTBEAT_INCREMENT_SECONDS) {
            validIncrement = delta;
        } else if (delta > MAX_HEARTBEAT_INCREMENT_SECONDS) {
            log.warn("Heartbeat anti-cheat ignored seek jump: studentId={}, lessonId={}, prevPos={}, newPos={}, delta={}s (max={}s)",
                    studentId, lessonId, previousPosition, clampedPosition, delta, MAX_HEARTBEAT_INCREMENT_SECONDS);
        }

        int candidateWatchedSeconds = previousWatched + validIncrement;
        if (effectiveDuration > 0) {
            candidateWatchedSeconds = Math.min(candidateWatchedSeconds, effectiveDuration);
        }

        // 4. Lưu đệm Redis Hash + Debounce 60s; chỉ flush xuống PostgreSQL (GREATEST) khi đủ 60s hoặc đạt ngưỡng 90%
        boolean wasCompleted = lessonProgress.getStatus() == LessonProgressStatus.COMPLETED;
        boolean meetsCompletionThreshold = effectiveDuration > 0
                && candidateWatchedSeconds >= (effectiveDuration * VIDEO_COMPLETION_THRESHOLD);
        OffsetDateTime now = OffsetDateTime.now();

        boolean shouldFlushToDb = heartbeatProgressBufferService.bufferAndShouldFlushToDb(
                studentId,
                lessonId,
                clampedPosition,
                candidateWatchedSeconds,
                effectiveDuration,
                meetsCompletionThreshold,
                now.toEpochSecond()
        );

        if (shouldFlushToDb) {
            lessonProgressRepository.updateHeartbeatProgressMonotonic(
                    lessonProgress.getId(),
                    candidateWatchedSeconds,
                    clampedPosition,
                    effectiveDuration,
                    now
            );
        }

        // 5. Nếu vừa hoàn thành bài học, tính toán lại % tiến độ tổng thể của khóa học
        boolean isCompleted = wasCompleted || meetsCompletionThreshold;
        if (!wasCompleted && meetsCompletionThreshold) {
            log.info("Lesson COMPLETED by 90% threshold! studentId={}, lessonId={}, watched={}/{}",
                    studentId, lessonId, candidateWatchedSeconds, effectiveDuration);
            recalculateCourseProgress(lessonProgress.getEnrollmentId());
        }

        return HeartbeatResponse.builder()
                .acknowledged(true)
                .nextHeartbeatSeconds(HEARTBEAT_INTERVAL_SECONDS)
                .isCompleted(isCompleted)
                .build();
    }

    // Kiểm tra khóa tuần tự (Sequential Lock) cho bài học: chặn nếu bài học hoặc bài quiz đứng trước chưa hoàn thành
    private void assertLessonUnlocked(LessonProgress lessonProgress) {
        Enrollment enrollment = enrollmentRepository.findById(lessonProgress.getEnrollmentId())
                .orElseThrow(() -> new EnrollmentException(EnrollmentErrorCode.NOT_ENROLLED));

        if (enrollment.getStatus() == EnrollmentStatus.CANCELLED) {
            throw new EnrollmentException(EnrollmentErrorCode.NOT_ENROLLED);
        }

        if (!Boolean.TRUE.equals(enrollment.getIsSequential())) {
            return;
        }

        boolean hasIncompletePreviousLesson = lessonProgressRepository
                .existsByEnrollmentIdAndLessonOrderLessThanAndStatusNot(
                        enrollment.getId(),
                        lessonProgress.getLessonOrder(),
                        LessonProgressStatus.COMPLETED
                );
        boolean hasUnpassedPreviousQuiz = quizProgressRepository
                .existsByEnrollmentIdAndItemOrderLessThanAndPassedFalse(
                        enrollment.getId(),
                        lessonProgress.getLessonOrder()
                );

        if (hasIncompletePreviousLesson || hasUnpassedPreviousQuiz) {
            log.warn("Sequential lock blocked lesson access: studentId={}, lessonId={}, lessonOrder={}",
                    lessonProgress.getStudentId(), lessonProgress.getLessonId(), lessonProgress.getLessonOrder());
            throw new EnrollmentException(EnrollmentErrorCode.LESSON_LOCKED);
        }
    }

    // Hàm tính toán lại % tiến độ khóa học (gộp cả lesson_progress VÀ quiz_progress) và kích hoạt Phase 1 cấp chứng chỉ khi đạt 100%
    @Transactional
    public Enrollment recalculateCourseProgress(UUID enrollmentId) {
        return enrollmentRepository.findById(enrollmentId).map(enrollment -> {
            long totalLessons = lessonProgressRepository.countByEnrollmentId(enrollmentId);
            long totalQuizzes = quizProgressRepository.countByEnrollmentId(enrollmentId);
            long totalItems = totalLessons + totalQuizzes;

            if (totalItems > 0) {
                long completedLessons = lessonProgressRepository.countByEnrollmentIdAndStatus(
                        enrollmentId, LessonProgressStatus.COMPLETED);
                long passedQuizzes = quizProgressRepository.countByEnrollmentIdAndPassedTrue(enrollmentId);
                long completedItems = completedLessons + passedQuizzes;

                BigDecimal percent = BigDecimal.valueOf(completedItems)
                        .multiply(BigDecimal.valueOf(100))
                        .divide(BigDecimal.valueOf(totalItems), 2, RoundingMode.HALF_UP);
                enrollment.setProgressPercent(percent);

                // Chỉ đánh dấu COMPLETED khi hoàn thành 100% cả bài học lẫn bài quiz (BR-PROGRESS-02)
                boolean allCompleted = completedLessons == totalLessons && passedQuizzes == totalQuizzes;
                boolean newlyCompleted = allCompleted && enrollment.getStatus() != EnrollmentStatus.COMPLETED;
                OffsetDateTime completedAt = OffsetDateTime.now();
                if (newlyCompleted) {
                    enrollment.setStatus(EnrollmentStatus.COMPLETED);
                    enrollment.setCompletedAt(completedAt);
                    log.info("Course COMPLETED 100%! enrollmentId={}", enrollmentId);
                }

                Enrollment saved = enrollmentRepository.save(enrollment);

                // Phase 1 Chứng chỉ bất biến 2 giai đoạn (BR-PROGRESS-03, DES-SRV-04 §6.1):
                // Tạo audit snapshot course_completions + bản ghi certificates (pdf_status = PENDING, certificate_uuid cố định)
                // + ghi Outbox COURSE_COMPLETED trong cùng DB transaction
                if (newlyCompleted) {
                    if (courseCompletionRepository.findByEnrollmentId(enrollmentId).isEmpty()) {
                        courseCompletionRepository.save(CourseCompletion.builder()
                                .enrollmentId(enrollmentId)
                                .studentId(saved.getStudentId())
                                .courseId(saved.getCourseId())
                                .completedAt(completedAt)
                                .totalLessonsCompleted((int) completedLessons)
                                .totalQuizzesPassed((int) passedQuizzes)
                                .build());
                    }

                    Certificate certificate = certificateRepository.findByEnrollmentId(enrollmentId)
                            .orElseGet(() -> certificateRepository.save(Certificate.builder()
                                    .certificateUuid(UUID.randomUUID())
                                    .enrollmentId(enrollmentId)
                                    .studentId(saved.getStudentId())
                                    .courseId(saved.getCourseId())
                                    .studentName("Student " + (saved.getStudentId() != null ? saved.getStudentId().toString().substring(0, 8) : "unknown"))
                                    .courseTitle("Course " + (saved.getCourseId() != null ? saved.getCourseId().toString().substring(0, 8) : "unknown"))
                                    .issuedAt(completedAt)
                                    .pdfS3Key(null)
                                    .pdfStatus(CertificatePdfStatus.PENDING)
                                    .status(CertificateStatus.ACTIVE)
                                    .build()));

                    outboxEventRepository.save(enrollmentEventFactory.createCourseCompletedEvent(
                            saved, certificate, completedLessons, passedQuizzes));
                }

                log.info("Updated course progress: enrollmentId={}, lessons={}/{}, quizzes={}/{}, percent={}%",
                        enrollmentId, completedLessons, totalLessons, passedQuizzes, totalQuizzes, percent);
                return saved;
            }
            return enrollment;
        }).orElse(null);
    }

    @Override
    @Transactional
    public LessonCompleteResponse completeLesson(UUID studentId, UUID lessonId) {
        log.info("Completing lesson: studentId={}, lessonId={}", studentId, lessonId);

        // 1. Lấy bản ghi tiến độ bài học của học viên & thẩm định Sequential Lock
        LessonProgress lessonProgress = lessonProgressRepository.findByStudentIdAndLessonId(studentId, lessonId)
                .orElseThrow(() -> new EnrollmentException(EnrollmentErrorCode.NOT_ENROLLED));
        assertLessonUnlocked(lessonProgress);

        // 2. Đánh dấu hoàn thành
        if (lessonProgress.getStatus() != LessonProgressStatus.COMPLETED) {
            lessonProgress.setStatus(LessonProgressStatus.COMPLETED);
            lessonProgress.setCompletedAt(OffsetDateTime.now());

            // Nếu là bài video, đẩy thời lượng xem lên tối đa
            if (lessonProgress.getDurationSeconds() != null && lessonProgress.getDurationSeconds() > 0) {
                lessonProgress.setWatchedSeconds(
                    Math.max(lessonProgress.getWatchedSeconds(), lessonProgress.getDurationSeconds())
                );
                lessonProgress.setLastPositionSeconds(lessonProgress.getDurationSeconds());
            }
            lessonProgressRepository.save(lessonProgress);
        }
        // Xóa bộ đệm Redis sau khi flush hoàn thành tức thì
        heartbeatProgressBufferService.clearBuffer(studentId, lessonId);

        // 3. Tính toán lại % tiến độ của khóa học
        Enrollment enrollment = recalculateCourseProgress(lessonProgress.getEnrollmentId());
        BigDecimal progressPercent = enrollment != null ? enrollment.getProgressPercent() : BigDecimal.ZERO;
        boolean isCourseCompleted = enrollment != null && enrollment.getStatus() == EnrollmentStatus.COMPLETED;

        // 4. Tìm bài học liền kề tiếp theo được mở khóa
        UUID nextUnlockedLessonId = lessonProgressRepository
                .findFirstByEnrollmentIdAndLessonOrderGreaterThanOrderByLessonOrderAsc(
                    lessonProgress.getEnrollmentId(), lessonProgress.getLessonOrder())
                .map(LessonProgress::getLessonId)
                .orElse(null);

        // 5. Trả về DTO
        return LessonCompleteResponse.builder()
                .lessonId(lessonId)
                .lessonStatus(LessonProgressStatus.COMPLETED)
                .progressPercent(progressPercent)
                .nextUnlockedLessonId(nextUnlockedLessonId)
                .isCourseCompleted(isCourseCompleted)
                .build();
    }

    @Override
    @Transactional
    public OfflineProgressSyncResponse syncOfflineProgress(UUID studentId, OfflineProgressSyncRequest request) {
        log.info("Syncing offline progress: studentId={}, courseId={}, itemsCount={}",
                studentId, request.getCourseId(), request.getSyncItems().size());

        // 1. Kiểm tra học viên có đang ghi danh khóa học này không
        Enrollment enrollment = enrollmentRepository.findByStudentIdAndCourseId(studentId, request.getCourseId())
                .orElseThrow(() -> new EnrollmentException(EnrollmentErrorCode.NOT_ENROLLED));

        // 2. Lấy toàn bộ tiến độ bài học của học viên trong khóa học
        List<LessonProgress> currentProgressList = lessonProgressRepository
                .findByEnrollmentIdOrderByLessonOrderAsc(enrollment.getId());

        Map<UUID, LessonProgress> progressMap = currentProgressList.stream()
                .collect(Collectors.toMap(LessonProgress::getLessonId, lp -> lp));

        // 3. Nếu có bất kỳ lessonId nào không thuộc khóa học -> Ném 400 và Rollback toàn bộ
        for (OfflineProgressSyncRequest.SyncItem item : request.getSyncItems()) {
            if (!progressMap.containsKey(item.getLessonId())) {
                log.warn("Invalid sync item: lessonId={} not found in courseId={}", item.getLessonId(), request.getCourseId());
                throw new EnrollmentException(EnrollmentErrorCode.INVALID_SYNC_PAYLOAD);
            }
        }

        // 4. Chống lùi tiến độ
        int syncedCount = 0;
        for (OfflineProgressSyncRequest.SyncItem item : request.getSyncItems()) {
            LessonProgress lp = progressMap.get(item.getLessonId());

            if (lp.getLessonType() == LessonType.VIDEO) {
                // Với Video: Cập nhật vị trí xem mới nhất và tích lũy thời lượng xem thực tế
                int newPosition = item.getLastPositionSeconds() != null ? item.getLastPositionSeconds() : 0;
                int newDuration = item.getDurationSeconds() != null ? item.getDurationSeconds() : lp.getDurationSeconds();
                lp.setDurationSeconds(newDuration);
                lp.setLastPositionSeconds(newPosition);

                int updatedWatched = Math.max(lp.getWatchedSeconds(), newPosition);
                lp.setWatchedSeconds(updatedWatched);

                // Kiểm tra ngưỡng 90% hoàn thành video
                if (lp.getStatus() != LessonProgressStatus.COMPLETED && newDuration > 0) {
                    if (updatedWatched >= newDuration * 0.9) {
                        lp.setStatus(LessonProgressStatus.COMPLETED);
                        lp.setCompletedAt(item.getClientTimestamp() != null ? item.getClientTimestamp() : OffsetDateTime.now());
                    } else if (updatedWatched > 0) {
                        lp.setStatus(LessonProgressStatus.IN_PROGRESS);
                    }
                }
            } else {
                // Với bài Reading: Nếu cờ isCompleted = true thì đánh dấu hoàn thành
                if (Boolean.TRUE.equals(item.getIsCompleted())) {
                    lp.setStatus(LessonProgressStatus.COMPLETED);
                    lp.setCompletedAt(item.getClientTimestamp() != null ? item.getClientTimestamp() : OffsetDateTime.now());
                }
            }
            lessonProgressRepository.save(lp);
            syncedCount++;
        }

        // 5. Tính toán lại % tiến độ tổng thể của khóa học
        Enrollment updatedEnrollment = recalculateCourseProgress(enrollment.getId());
        BigDecimal progressPercent = updatedEnrollment != null ? updatedEnrollment.getProgressPercent() : enrollment.getProgressPercent();
        boolean isCourseCompleted = updatedEnrollment != null && updatedEnrollment.getStatus() == EnrollmentStatus.COMPLETED;

        return OfflineProgressSyncResponse.builder()
                .syncedCount(syncedCount)
                .courseProgressPercent(progressPercent)
                .isCourseCompleted(isCourseCompleted)
                .syncedAt(OffsetDateTime.now())
                .build();
    }

    @Override
    public Page<MyEnrollmentItemResponse> getMyEnrollments(UUID studentId, EnrollmentStatus status, Pageable pageable) {
        log.info("Fetching my enrollments: studentId={}, status={}, page={}", studentId, status, pageable.getPageNumber());

        // 1. Phân trang lấy các lượt ghi danh (có lọc theo trạng thái nếu có truyền vào)
        Page<Enrollment> enrollmentPage = (status != null)
            ? enrollmentRepository.findByStudentIdAndStatus(studentId, status, pageable)
            : enrollmentRepository.findByStudentId(studentId, pageable);

        List<Enrollment> content = enrollmentPage.getContent();
        if (content.isEmpty()) {
            return enrollmentPage.map(e -> MyEnrollmentItemResponse.builder().enrollmentId(e.getId()).build());
        }

        // 2. Truy vấn batch chứng chỉ từ enrollment_db (tránh N+1)
        List<UUID> enrollmentIds = content.stream().map(Enrollment::getId).toList();
        Map<UUID, Certificate> certificateByEnrollmentId = new HashMap<>();
        List<Certificate> certs = certificateRepository.findByEnrollmentIdIn(enrollmentIds);
        if (certs != null) {
            for (Certificate cert : certs) {
                certificateByEnrollmentId.put(cert.getEnrollmentId(), cert);
            }
        }

        // 3. Làm giàu metadata khóa học (tên khóa học, giảng viên, tổng thời lượng) & tên thật bên ngoài DB transaction
        Map<UUID, CourseMetadataResponse> courseMetaMap = new HashMap<>();
        Set<UUID> userIdsToFetch = new HashSet<>();
        for (Enrollment enrollment : content) {
            UUID cid = enrollment.getCourseId();
            if (cid != null && !courseMetaMap.containsKey(cid)) {
                CourseMetadataResponse meta = courseGuardClient.getCourseMetadataOptional(cid);
                courseMetaMap.put(cid, meta);
                if (meta != null && meta.instructorId() != null) {
                    userIdsToFetch.add(meta.instructorId());
                }
            }
            Certificate cert = certificateByEnrollmentId.get(enrollment.getId());
            if (cert != null && isPlaceholderName(cert.getStudentName(), "Student ") && cert.getStudentId() != null) {
                userIdsToFetch.add(cert.getStudentId());
            }
        }
        Map<UUID, String> userNamesMap = fetchUserDisplayNames(userIdsToFetch);

        // 4. Chuyển đổi từng Enrollment sang DTO kèm bài học gần nhất & chứng chỉ thật (loại bỏ enrollment mồ côi của khóa đã bị xóa)
        List<MyEnrollmentItemResponse> items = new ArrayList<>();
        for (Enrollment enrollment : content) {
            CourseMetadataResponse meta = courseMetaMap.get(enrollment.getCourseId());
            Certificate cert = certificateByEnrollmentId.get(enrollment.getId());
            if (meta == null && cert == null) {
                log.warn("Skipping orphaned enrollment {} referencing missing courseId={}", enrollment.getId(), enrollment.getCourseId());
                continue;
            }

            MyEnrollmentItemResponse.LastLessonInfo lastLesson = lessonProgressRepository
                    .findFirstByEnrollmentIdAndStatusOrderByUpdatedAtDesc(enrollment.getId(), LessonProgressStatus.IN_PROGRESS)
                    .or(() -> lessonProgressRepository.findFirstByEnrollmentIdAndStatusOrderByUpdatedAtDesc(enrollment.getId(),
                    LessonProgressStatus.COMPLETED))
                    .map(lp -> MyEnrollmentItemResponse.LastLessonInfo.builder()
                            .lessonId(lp.getLessonId())
                            .lastPositionSeconds(lp.getLastPositionSeconds())
                            .durationSeconds(lp.getDurationSeconds())
                            .build())
                    .orElse(null);

            String resolvedCourseTitle = meta != null && meta.title() != null && !meta.title().isBlank()
                    ? meta.title().trim()
                    : (cert != null ? cert.getCourseTitle() : null);
            String resolvedInstructorName = meta != null && meta.instructorId() != null
                    ? userNamesMap.get(meta.instructorId())
                    : null;

            MyEnrollmentItemResponse.CertificateInfo certInfo = null;
            if (cert != null) {
                String certStudentName = resolveDisplayValue(
                        cert.getStudentName(), "Student ", userNamesMap.get(cert.getStudentId()));
                String certCourseTitle = resolveDisplayValue(
                        cert.getCourseTitle(), "Course ", meta != null ? meta.title() : null);
                certInfo = MyEnrollmentItemResponse.CertificateInfo.builder()
                        .certificateUuid(cert.getCertificateUuid())
                        .studentName(certStudentName)
                        .courseTitle(certCourseTitle)
                        .issuedAt(cert.getIssuedAt())
                        .pdfStatus(cert.getPdfStatus())
                        .downloadUrl(resolveDownloadUrl(cert))
                        .build();
            }

            items.add(MyEnrollmentItemResponse.builder()
                    .enrollmentId(enrollment.getId())
                    .courseId(enrollment.getCourseId())
                    .courseTitle(resolvedCourseTitle)
                    .instructorName(resolvedInstructorName)
                    .totalLessons(meta != null ? meta.totalLessons() : null)
                    .totalDurationSeconds(meta != null ? meta.totalDurationSeconds() : null)
                    .status(enrollment.getStatus())
                    .progressPercent(enrollment.getProgressPercent())
                    .enrolledAt(enrollment.getCreatedAt())
                    .lastAccessedAt(enrollment.getLastAccessedAt())
                    .lastLesson(lastLesson)
                    .certificateUuid(cert != null ? cert.getCertificateUuid() : null)
                    .certificate(certInfo)
                    .build());
        }
        long adjustedTotal = Math.max(items.size(), enrollmentPage.getTotalElements() - (content.size() - items.size()));
        return new PageImpl<>(items, pageable, adjustedTotal);
    }

    @Override
    public CertificateResponse getCertificate(UUID certificateUuid) {
        log.info("Fetching certificate verification: certificateUuid={}", certificateUuid);

        // 1. Tìm bản ghi chứng chỉ theo mã UUID công khai
        Certificate cert = certificateRepository.findByCertificateUuid(certificateUuid)
            .orElseThrow(() -> new EnrollmentException(EnrollmentErrorCode.CERTIFICATE_NOT_FOUND));

        // 2. Bổ sung tên học viên / tên khóa học nếu bản ghi cũ còn placeholder (bên ngoài DB transaction)
        String resolvedStudentName = cert.getStudentName();
        if (isPlaceholderName(resolvedStudentName, "Student ") && cert.getStudentId() != null) {
            resolvedStudentName = resolveDisplayValue(
                    resolvedStudentName, "Student ", fetchSingleUserDisplayName(cert.getStudentId()));
        }
        String resolvedCourseTitle = cert.getCourseTitle();
        if (isPlaceholderName(resolvedCourseTitle, "Course ") && cert.getCourseId() != null) {
            CourseMetadataResponse meta = courseGuardClient.getCourseMetadataOptional(cert.getCourseId());
            resolvedCourseTitle = resolveDisplayValue(
                    resolvedCourseTitle, "Course ", meta != null ? meta.title() : null);
        }

        // 3. Nếu trạng thái PDF đã READY thì sinh Pre-signed GET URL động từ MinIO (TTL 15 phút, DES-SRV-04 §6.4)
        String downloadUrl = resolveDownloadUrl(cert);

        // 4. Trả về thông tin văn bằng
        return CertificateResponse.builder()
                .certificateUuid(cert.getCertificateUuid())
                .courseId(cert.getCourseId())
                .courseTitle(resolvedCourseTitle)
                .studentId(cert.getStudentId())
                .studentName(resolvedStudentName)
                .issuedAt(cert.getIssuedAt())
                .pdfStatus(cert.getPdfStatus())
                .downloadUrl(downloadUrl)
                .build();
    }

    @Override
    public byte[] downloadCertificatePdf(UUID certificateUuid) {
        Certificate cert = certificateRepository.findByCertificateUuid(certificateUuid)
                .orElseThrow(() -> new EnrollmentException(EnrollmentErrorCode.CERTIFICATE_NOT_FOUND));

        if (cert.getPdfStatus() == CertificatePdfStatus.READY && cert.getPdfS3Key() != null) {
            byte[] storedBytes = certificateStorageService.downloadPdf(cert.getPdfS3Key());
            if (storedBytes != null && storedBytes.length > 0) {
                return storedBytes;
            }
        }

        String resolvedStudentName = cert.getStudentName();
        if (isPlaceholderName(resolvedStudentName, "Student ") && cert.getStudentId() != null) {
            resolvedStudentName = resolveDisplayValue(
                    resolvedStudentName, "Student ", fetchSingleUserDisplayName(cert.getStudentId()));
        }
        String resolvedCourseTitle = cert.getCourseTitle();
        if (isPlaceholderName(resolvedCourseTitle, "Course ") && cert.getCourseId() != null) {
            CourseMetadataResponse meta = courseGuardClient.getCourseMetadataOptional(cert.getCourseId());
            resolvedCourseTitle = resolveDisplayValue(
                    resolvedCourseTitle, "Course ", meta != null ? meta.title() : null);
        }

        Certificate renderModel = Certificate.builder()
                .certificateUuid(cert.getCertificateUuid())
                .studentId(cert.getStudentId())
                .courseId(cert.getCourseId())
                .studentName(resolvedStudentName)
                .courseTitle(resolvedCourseTitle)
                .issuedAt(cert.getIssuedAt())
                .build();
        CertificatePdfGenerator generator = certificatePdfGenerator != null
                ? certificatePdfGenerator
                : new CertificatePdfGenerator();
        return generator.generatePdf(renderModel);
    }

    private String resolveDownloadUrl(Certificate cert) {
        if (cert.getPdfStatus() == CertificatePdfStatus.READY && cert.getPdfS3Key() != null) {
            String url = certificateStorageService.generatePresignedDownloadUrl(cert.getPdfS3Key());
            if (url != null) {
                return url;
            }
        }
        return "/api/v1/certificates/" + cert.getCertificateUuid() + "/download";
    }

    private Map<UUID, String> fetchUserDisplayNames(Set<UUID> userIds) {
        Map<UUID, String> names = new HashMap<>();
        if (authClient == null || userIds == null || userIds.isEmpty()) {
            return names;
        }
        try {
            ApiResponse<List<AuthUserSummary>> response = authClient.getUsersBatch(Map.of("userIds", userIds));
            if (response != null && response.getData() != null) {
                for (AuthUserSummary user : response.getData()) {
                    if (user != null && user.userId() != null) {
                        String display = user.resolvedDisplayName();
                        if (display != null && !display.isBlank()) {
                            names.put(user.userId(), display);
                        }
                    }
                }
            }
        } catch (Exception ex) {
            log.warn("Optional auth-service batch user lookup failed: {}", ex.getMessage());
        }
        return names;
    }

    private String fetchSingleUserDisplayName(UUID userId) {
        if (authClient == null || userId == null) {
            return null;
        }
        try {
            ApiResponse<AuthUserSummary> response = authClient.getUserById(userId);
            return response != null && response.getData() != null
                    ? response.getData().resolvedDisplayName()
                    : null;
        } catch (Exception ex) {
            log.warn("Optional auth-service user lookup failed for userId={}: {}", userId, ex.getMessage());
            return null;
        }
    }

    private String resolveDisplayValue(String currentValue, String placeholderPrefix, String resolvedCandidate) {
        if (!isPlaceholderName(currentValue, placeholderPrefix)) {
            return currentValue;
        }
        if (resolvedCandidate != null && !resolvedCandidate.isBlank()) {
            return resolvedCandidate.trim();
        }
        return currentValue;
    }

    private boolean isPlaceholderName(String value, String prefix) {
        return value == null || value.isBlank() || value.startsWith(prefix);
    }

    @Override 
    @Transactional(readOnly = true)
    public EnrollmentCheckResponse checkEnrollment(UUID studentId, UUID courseId, UUID quizId) {
        log.info("Checking internal enrollment: studentId={}, courseId={}, quizId={}", studentId, courseId, quizId);

        // 1. Kiểm tra học viên có đăng ký khóa học này không
        Optional<Enrollment> enrollmentOpt = enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId);
        if (enrollmentOpt.isEmpty() || enrollmentOpt.get().getStatus() == EnrollmentStatus.CANCELLED) {
            return new EnrollmentCheckResponse(false, null, BigDecimal.ZERO, false, "NOT_ENROLLED", null);
        }

        Enrollment enrollment = enrollmentOpt.get();

        // 2. Nếu không hỏi bài quiz nào cụ thể (ví dụ Community Service gọi check quyền review/Q&A)
        if (quizId == null) {
            return new EnrollmentCheckResponse(
                true,
                enrollment.getStatus().name(),
                enrollment.getProgressPercent(),
                true,
                null,
                enrollment.getCreatedAt().toInstant()
            );
        }

        // 3. Nếu có hỏi bài Quiz (Assessment Service gọi để kiểm tra quyền thi)
        // Nếu khóa học ở chế độ tự do (không tuần tự) -> Mở khóa luôn
        if (!Boolean.TRUE.equals(enrollment.getIsSequential())) {
            return new EnrollmentCheckResponse(
                true,
                enrollment.getStatus().name(),
                enrollment.getProgressPercent(),
                true,
                null,
                enrollment.getCreatedAt().toInstant()
            );
        }

        // 4. Nếu khóa học ở chế độ tuần tự -> Thẩm định điều kiện mở khóa tuần tự
        Optional<QuizProgress> targetQuizOpt = quizProgressRepository.findByEnrollmentIdAndQuizId(enrollment.getId(), quizId);
        if (targetQuizOpt.isEmpty()) {
            return new EnrollmentCheckResponse(
                true,
                enrollment.getStatus().name(),
                enrollment.getProgressPercent(),
                false,
                "QUIZ_NOT_FOUND",
                enrollment.getCreatedAt().toInstant()
            );
        }

        QuizProgress targetQuiz = targetQuizOpt.get();

        // Kiểm tra xem tất cả các bài học có thứ tự đứng trước quiz này đã hoàn thành chưa
        List<LessonProgress> previousLessons = lessonProgressRepository.findByEnrollmentIdOrderByLessonOrderAsc(enrollment.getId());
        boolean allPreviousLessonsCompleted = previousLessons.stream()
                .filter(lp -> lp.getLessonOrder() < targetQuiz.getItemOrder())
                .allMatch(lp -> lp.getStatus() == LessonProgressStatus.COMPLETED);

        // Kiểm tra xem tất cả các bài quiz có thứ tự đứng trước quiz này đã pass chưa
        List<QuizProgress> previousQuizzes = quizProgressRepository.findByEnrollmentIdOrderByItemOrderAsc(enrollment.getId());
        boolean allPreviousQuizzesPassed = previousQuizzes.stream()
                .filter(qp -> qp.getItemOrder() < targetQuiz.getItemOrder())
                .allMatch(qp -> Boolean.TRUE.equals(qp.getPassed()));
        
        boolean isUnlocked = allPreviousLessonsCompleted && allPreviousQuizzesPassed;
        String lockedReason = isUnlocked ? null : "PREVIOUS_LESSON_INCOMPLETE";

        return new EnrollmentCheckResponse(
            true,
            enrollment.getStatus().name(),
            enrollment.getProgressPercent(),
            isUnlocked,
            lockedReason,
            enrollment.getCreatedAt().toInstant()
        );
    }

    @Override 
    @Transactional(readOnly = true)
    public CourseMetricsResponse getCourseMetrics(UUID courseId) {
        log.info("Calculating instructor course metrics: courseId={}", courseId);

        // 1. Thống kê số lượng ghi danh và phân loại trạng thái
        long totalEnrolled = enrollmentRepository.countByCourseId(courseId);
        long activeLearners = enrollmentRepository.countByCourseIdAndStatus(courseId, EnrollmentStatus.ACTIVE);
        long completedCount = enrollmentRepository.countByCourseIdAndStatus(courseId, EnrollmentStatus.COMPLETED);

        // 2. Tính tỷ lệ hoàn thành
        BigDecimal completionRate = BigDecimal.ZERO;
        if (totalEnrolled > 0) {
            completionRate = BigDecimal.valueOf(completedCount)
                .multiply(BigDecimal.valueOf(100))
                .divide(BigDecimal.valueOf(totalEnrolled), 2, RoundingMode.HALF_UP);
        }

        // 3. Lấy tiến độ trung bình của khóa học
        BigDecimal avgPercent = enrollmentRepository.getAverageProgressPercent(courseId);
        BigDecimal averageProgress = (avgPercent != null)
                ? avgPercent.setScale(2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;

        return CourseMetricsResponse.builder()
                .courseId(courseId)
                .totalEnrolled(totalEnrolled)
                .activeLearners(activeLearners)
                .completedCount(completedCount)
                .completionRatePercent(completionRate)
                .averageProgressPercent(averageProgress)
                .build();
    }

    private static final String PLATFORM_METRICS_CACHE_KEY = "platform:metrics:summary";
    private static final Duration PLATFORM_METRICS_TTL = Duration.ofSeconds(60);

    @Override 
    @Transactional (readOnly = true)
    public PlatformMetricsResponse getPlatformMetrics() {
        // 1. Kiểm tra Cache-Aside trên Redis trước
        try {
            String cachedJson = redisTemplate.opsForValue().get(PLATFORM_METRICS_CACHE_KEY);
            if (cachedJson != null && !cachedJson.isBlank()) {
                log.info("Platform metrics CACHE HIT! Returning from Redis (< 2ms)");
                return objectMapper.readValue(cachedJson, PlatformMetricsResponse.class);
            }
        } catch (Exception e) {
            log.warn("Redis cache read failed (Fail-Open), querying database: {}", e.getMessage());
        }

        // 2. Truy vấn Database PostgreSQL tính toán số liệu toàn sàn
        log.info("Platform metrics CACHE MISS! Querying PostgreSQL database...");
        long totalEnrollments = enrollmentRepository.count();
        long totalCompletions = enrollmentRepository.countByStatus(EnrollmentStatus.COMPLETED);

        BigDecimal completionRate = BigDecimal.ZERO;
        if (totalEnrollments > 0) {
            completionRate = BigDecimal.valueOf(totalCompletions)
                    .multiply(BigDecimal.valueOf(100))
                    .divide(BigDecimal.valueOf(totalEnrollments), 2, RoundingMode.HALF_UP);
        }

        PlatformMetricsResponse response = PlatformMetricsResponse.builder()
                .totalEnrollments(totalEnrollments)
                .totalCompletions(totalCompletions)
                .platformCompletionRatePercent(completionRate)
                .measuredAt(OffsetDateTime.now())
                .build();

        // 3. Ghi kết quả vào Redis Cache với thời hạn sống TTL 60 giây
        try {
            String jsonToCache = objectMapper.writeValueAsString(response);
            redisTemplate.opsForValue().set(PLATFORM_METRICS_CACHE_KEY, jsonToCache, PLATFORM_METRICS_TTL);
            log.info("Cached platform metrics to Redis with TTL: 60s");
        } catch (Exception e) {
            log.warn("Failed to write platform metrics to Redis cache: {}", e.getMessage());
        }

        return response;
    }

    @Override
    @Transactional(readOnly = true)
    public AdminEnrollmentMetricsResponse getAdminDashboardMetrics(String range) {
        String normalizedRange = (range == null || range.isBlank()) ? "7d" : range.trim().toLowerCase();
        if (!List.of("24h", "7d", "30d", "12m").contains(normalizedRange)) {
            normalizedRange = "7d";
        }

        List<Enrollment> allEnrollments = enrollmentRepository.findAll();
        long totalEnrollments = allEnrollments.size();
        long totalCompletions = allEnrollments.stream()
                .filter(e -> e.getStatus() == EnrollmentStatus.COMPLETED)
                .count();

        BigDecimal completionRate = BigDecimal.ZERO;
        if (totalEnrollments > 0) {
            completionRate = BigDecimal.valueOf(totalCompletions)
                    .multiply(BigDecimal.valueOf(100))
                    .divide(BigDecimal.valueOf(totalEnrollments), 2, RoundingMode.HALF_UP);
        }

        ZoneId vnZone = ZoneId.of("Asia/Ho_Chi_Minh");
        OffsetDateTime now = OffsetDateTime.now(vnZone);
        OffsetDateTime periodStart = switch (normalizedRange) {
            case "24h" -> now.minusHours(24);
            case "30d" -> now.minusDays(30);
            case "12m" -> now.minusMonths(12);
            default -> now.minusDays(7);
        };

        long newInPeriod = 0L;
        Set<UUID> activeLearnersSet = new HashSet<>();
        Map<UUID, List<Enrollment>> byCourse = new HashMap<>();

        for (Enrollment e : allEnrollments) {
            if (e.getCourseId() != null) {
                byCourse.computeIfAbsent(e.getCourseId(), k -> new ArrayList<>()).add(e);
            }
            if (e.getCreatedAt() != null && !e.getCreatedAt().isBefore(periodStart)) {
                newInPeriod++;
            }
            OffsetDateTime activityTime = e.getLastAccessedAt() != null ? e.getLastAccessedAt() : e.getCreatedAt();
            if (activityTime != null && !activityTime.isBefore(periodStart) && e.getStudentId() != null) {
                activeLearnersSet.add(e.getStudentId());
            }
        }

        List<AdminEnrollmentMetricsResponse.TimeSeriesPoint> timeSeries = buildEnrollmentTimeSeries(allEnrollments, normalizedRange, now, vnZone);

        List<AdminEnrollmentMetricsResponse.CourseStatItem> courseStats = byCourse.entrySet().stream()
                .map(entry -> {
                    List<Enrollment> list = entry.getValue();
                    long total = list.size();
                    long completed = list.stream().filter(e -> e.getStatus() == EnrollmentStatus.COMPLETED).count();
                    BigDecimal rate = total > 0
                            ? BigDecimal.valueOf(completed).multiply(BigDecimal.valueOf(100)).divide(BigDecimal.valueOf(total), 1, RoundingMode.HALF_UP)
                            : BigDecimal.ZERO;
                    BigDecimal progressSum = list.stream()
                            .map(e -> e.getProgressPercent() != null ? e.getProgressPercent() : BigDecimal.ZERO)
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
                    BigDecimal avgProgress = total > 0
                            ? progressSum.divide(BigDecimal.valueOf(total), 1, RoundingMode.HALF_UP)
                            : BigDecimal.ZERO;
                    return AdminEnrollmentMetricsResponse.CourseStatItem.builder()
                            .courseId(entry.getKey())
                            .totalEnrollments(total)
                            .completedCount(completed)
                            .completionRatePercent(rate)
                            .avgProgressPercent(avgProgress)
                            .build();
                })
                .toList();

        return AdminEnrollmentMetricsResponse.builder()
                .range(normalizedRange)
                .totalEnrollments(totalEnrollments)
                .totalCompletions(totalCompletions)
                .platformCompletionRatePercent(completionRate)
                .newEnrollmentsInPeriod(newInPeriod)
                .activeLearnersInPeriod(activeLearnersSet.size())
                .timeSeries(timeSeries)
                .courseStats(courseStats)
                .measuredAt(now)
                .build();
    }

    private List<AdminEnrollmentMetricsResponse.TimeSeriesPoint> buildEnrollmentTimeSeries(
            List<Enrollment> allEnrollments,
            String range,
            OffsetDateTime now,
            ZoneId vnZone
    ) {
        record Bucket(String label, OffsetDateTime start, OffsetDateTime end) {}
        List<Bucket> buckets = new ArrayList<>();

        switch (range) {
            case "24h" -> {
                DateTimeFormatter fmt = DateTimeFormatter.ofPattern("HH:mm");
                for (int i = 5; i >= 0; i--) {
                    OffsetDateTime bStart = now.minusHours((long) (i + 1) * 4);
                    OffsetDateTime bEnd = now.minusHours((long) i * 4);
                    buckets.add(new Bucket(bEnd.atZoneSameInstant(vnZone).format(fmt), bStart, bEnd));
                }
            }
            case "30d" -> {
                for (int i = 3; i >= 0; i--) {
                    OffsetDateTime bStart = now.minusDays((long) (i + 1) * 7).truncatedTo(java.time.temporal.ChronoUnit.DAYS);
                    OffsetDateTime bEnd = (i == 0) ? now.plusSeconds(1) : now.minusDays((long) i * 7).truncatedTo(java.time.temporal.ChronoUnit.DAYS);
                    buckets.add(new Bucket("Tuần " + (4 - i), bStart, bEnd));
                }
            }
            case "12m" -> {
                DateTimeFormatter fmt = DateTimeFormatter.ofPattern("MM/yy");
                for (int i = 11; i >= 0; i--) {
                    OffsetDateTime monthStart = now.minusMonths(i).withDayOfMonth(1).truncatedTo(java.time.temporal.ChronoUnit.DAYS);
                    OffsetDateTime monthEnd = (i == 0) ? now.plusSeconds(1) : monthStart.plusMonths(1);
                    buckets.add(new Bucket("T" + monthStart.atZoneSameInstant(vnZone).format(fmt), monthStart, monthEnd));
                }
            }
            default -> {
                DateTimeFormatter fmt = DateTimeFormatter.ofPattern("dd/MM");
                for (int i = 6; i >= 0; i--) {
                    OffsetDateTime dayStart = now.minusDays(i).truncatedTo(java.time.temporal.ChronoUnit.DAYS);
                    OffsetDateTime dayEnd = (i == 0) ? now.plusSeconds(1) : dayStart.plusDays(1);
                    buckets.add(new Bucket(dayStart.atZoneSameInstant(vnZone).format(fmt), dayStart, dayEnd));
                }
            }
        }

        List<AdminEnrollmentMetricsResponse.TimeSeriesPoint> points = new ArrayList<>();
        for (Bucket bucket : buckets) {
            long enrollCount = 0L;
            Set<UUID> activeStudents = new HashSet<>();
            for (Enrollment e : allEnrollments) {
                OffsetDateTime created = e.getCreatedAt();
                if (created != null && !created.isBefore(bucket.start()) && created.isBefore(bucket.end())) {
                    enrollCount++;
                }
                OffsetDateTime activity = e.getLastAccessedAt() != null ? e.getLastAccessedAt() : created;
                if (activity != null && !activity.isBefore(bucket.start()) && activity.isBefore(bucket.end()) && e.getStudentId() != null) {
                    activeStudents.add(e.getStudentId());
                }
            }
            points.add(AdminEnrollmentMetricsResponse.TimeSeriesPoint.builder()
                    .label(bucket.label())
                    .enrollments(enrollCount)
                    .activeUsers(activeStudents.size())
                    .build());
        }
        return points;
    }
}