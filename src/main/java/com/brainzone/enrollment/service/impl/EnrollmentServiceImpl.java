package com.brainzone.enrollment.service.impl;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.brainzone.enrollment.client.CourseClient;
import com.brainzone.enrollment.dto.internal.CourseStructureResponse;
import com.brainzone.enrollment.dto.internal.LessonVideoUrlResponse;
import com.brainzone.enrollment.dto.response.EnrollmentResponse;
import com.brainzone.enrollment.entity.Certificate;
import com.brainzone.enrollment.entity.Enrollment;
import com.brainzone.enrollment.enums.CertificatePdfStatus;
import com.brainzone.enrollment.enums.EnrollmentStatus;
import com.brainzone.enrollment.repository.CertificateRepository;
import com.brainzone.enrollment.repository.EnrollmentRepository;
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
    private final EnrollmentRepository enrollmentRepository;
    private final LessonProgressRepository lessonProgressRepository;
    private final QuizProgressRepository quizProgressRepository;
    private final StreamMutexService streamMutexService;
    private final CertificateRepository certificateRepository;
    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final CourseClient courseClient;

    @Override
    @Transactional
    public EnrollmentResult enrollCourse(UUID studentId, UUID courseId) {
        log.info("Processing enrollment: studentId={}, courseId={}", studentId, courseId);

        // 1. Kiểm tra tính Idempotent: Đã ghi danh chưa?
        Optional<Enrollment> existingOpt = enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId);

        if (existingOpt.isPresent()) {
            Enrollment existing = existingOpt.get();
            if (existing.getStatus() == EnrollmentStatus.ACTIVE) {
                log.info("Student already has ACTIVE enrollment. Returning existing record.");
                return new EnrollmentResult(EnrollmentResponse.fromEntity(existing), false); // isNewlyCreated = false
            }

            // Nếu đã từng CANCELLED -> Kích hoạt lại
            existing.setStatus(EnrollmentStatus.ACTIVE);
            existing.setLastAccessedAt(OffsetDateTime.now());
            Enrollment updated = enrollmentRepository.save(existing);
            return new EnrollmentResult(EnrollmentResponse.fromEntity(updated), false);
        }

        // 2. Lấy cấu trúc khóa học thật từ course-service qua OpenFeign
        CourseStructureResponse structure = courseClient.getCourseStructure(courseId);
        boolean isSequential = structure != null && "SEQUENTIAL".equalsIgnoreCase(structure.learningMode());

        // TODO (RabbitMQ Outbox): Ghi outbox_events sự kiện "ENROLLMENT_CREATED"
        Enrollment newEnrollment = Enrollment.builder()
                .studentId(studentId)
                .courseId(courseId)
                .status(EnrollmentStatus.ACTIVE)
                .progressPercent(BigDecimal.ZERO)
                .isSequential(isSequential)
                .lastAccessedAt(OffsetDateTime.now())
                .build();

        Enrollment saved = enrollmentRepository.save(newEnrollment);

        // Khởi tạo sẵn lesson_progress từ đề cương thật của course-service
        if (structure != null && structure.chapters() != null) {
            List<LessonProgress> initialProgress = new java.util.ArrayList<>();
            int globalOrder = 1;
            for (CourseStructureResponse.ChapterStructureResponse chapter : structure.chapters()) {
                if (chapter.lessons() == null) {
                    continue;
                }
                for (CourseStructureResponse.LessonStructureResponse lesson : chapter.lessons()) {
                    LessonType mappedType = "VIDEO".equalsIgnoreCase(lesson.lessonType())
                            ? LessonType.VIDEO
                            : LessonType.READING;
                    initialProgress.add(LessonProgress.builder()
                            .enrollmentId(saved.getId())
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
            if (!initialProgress.isEmpty()) {
                lessonProgressRepository.saveAll(initialProgress);
            }
        }

        log.info("New enrollment created successfully! enrollmentId={}", saved.getId());

        return new EnrollmentResult(EnrollmentResponse.fromEntity(saved), true); // isNewlyCreated = true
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
    @Transactional
    public PlaybackSessionResponse createPlaybackSession(UUID studentId, UUID lessonId, String deviceId) {
        log.info("Creating playback session: studentId={}, lessonId={}, deviceId={}", studentId, lessonId, deviceId);

        // 1. Học viên đã có mục tiến độ bài học chưa?
        // TODO (OpenFeign): Nếu chưa có tiến độ (chưa ghi danh), sau này gọi courseClient.checkFreePreview(lessonId).
        // Nếu bài cho xem thử thì vẫn cho qua và set cờ isFreePreview = true!
        LessonProgress lessonProgress = lessonProgressRepository.findByStudentIdAndLessonId(studentId, lessonId)
                .orElseThrow(() -> new EnrollmentException(EnrollmentErrorCode.NOT_ENROLLED));

        // 2. Chiếm quyền phát độc quyền trên Redis Mutex
        PlaybackSession session = streamMutexService.acquireSession(studentId, lessonId, deviceId);

        // 3. Lấy Pre-signed URL video thật từ course-service qua OpenFeign
        LessonVideoUrlResponse videoData = courseClient.getLessonVideoUrl(lessonId);

        // 4. Trả về thông tin phát kèm mốc dừng lần trước (lastPositionSeconds) để tua video
        return PlaybackSessionResponse.builder()
                .lessonId(lessonId)
                .sessionId(session.getSessionId())
                .videoSourceType(videoData.videoSourceType())
                .playbackUrl(videoData.videoUrl())
                .lastStopPosition(lessonProgress.getLastPositionSeconds())
                .durationSeconds(videoData.durationSeconds() != null ? videoData.durationSeconds() : lessonProgress.getDurationSeconds())
                .heartbeatIntervalSeconds(10)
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

        // 2. Lấy bản ghi tiến độ bài học của học viên
        LessonProgress lessonProgress = lessonProgressRepository.findByStudentIdAndLessonId(studentId, lessonId)
            .orElseThrow(() -> new EnrollmentException(EnrollmentErrorCode.NOT_ENROLLED));
        
        // 3. Cập nhật vị trí xem hiện tại & tích lũy thời lượng xem thực tế (chống tua lùi)
        lessonProgress.setLastPositionSeconds(request.getCurrentPositionSeconds());
        lessonProgress.setDurationSeconds(request.getDurationSeconds());
        int updatedWatchedSeconds = Math.max(lessonProgress.getWatchedSeconds(), request.getCurrentPositionSeconds());
        lessonProgress.setWatchedSeconds(updatedWatchedSeconds);

        // 4. Kiểm tra ngưỡng hoàn thành 90% video
        boolean isNewlyCompleted = false;
        if (lessonProgress.getStatus() != LessonProgressStatus.COMPLETED) {
            double thresholdSeconds = request.getDurationSeconds() * 0.9;
            if (updatedWatchedSeconds >= thresholdSeconds) {
                lessonProgress.setStatus(LessonProgressStatus.COMPLETED);
                lessonProgress.setCompletedAt(OffsetDateTime.now());
                isNewlyCompleted = true;
                log.info("Lesson COMPLETED by 90% threshold! studentId={}, lessonId={}", studentId, lessonId);
            } else {
                lessonProgress.setStatus(LessonProgressStatus.IN_PROGRESS);
            }
        }
        lessonProgressRepository.save(lessonProgress);

        // 5. Nếu vừa hoàn thành bài học, tính toán lại % tiến độ tổng thể của khóa học
        if (isNewlyCompleted) {
            recalculateCourseProgress(lessonProgress.getEnrollmentId());
        }

        return HeartbeatResponse.builder()
                .acknowledged(true)
                .nextHeartbeatSeconds(10)
                .isCompleted(lessonProgress.getStatus() == LessonProgressStatus.COMPLETED)
                .build();
    }

    // Hàm phụ tính toán lại % tiến độ khóa học và thẩm định điều kiện hoàn thành 100%
    private Enrollment recalculateCourseProgress(UUID enrollmentId) {
        return enrollmentRepository.findById(enrollmentId).map(enrollment -> {
            long totalLessons = lessonProgressRepository.countByEnrollmentId(enrollmentId);

            if (totalLessons > 0) {
                long completedLessons = lessonProgressRepository.countByEnrollmentIdAndStatus(
                    enrollmentId, LessonProgressStatus.COMPLETED);
                BigDecimal percent = BigDecimal.valueOf(completedLessons)
                        .multiply(BigDecimal.valueOf(100))
                        .divide(BigDecimal.valueOf(totalLessons), 2, RoundingMode.HALF_UP);
                enrollment.setProgressPercent(percent);

                // Nếu đạt 100%, tự động đánh dấu hoàn thành khóa học
                if (percent.compareTo(BigDecimal.valueOf(100)) >= 0) {
                    enrollment.setStatus(EnrollmentStatus.COMPLETED);
                    enrollment.setCompletedAt(OffsetDateTime.now());
                    log.info("Course COMPLETED 100%! enrollmentId={}", enrollmentId);
                }

                Enrollment saved = enrollmentRepository.save(enrollment);
                log.info("Updated course progress: enrollmentId={}, percent={}%", enrollmentId, percent);
                return saved;
            }
            return enrollment;
        }).orElse(null);
    }

    @Override
    @Transactional
    public LessonCompleteResponse completeLesson(UUID studentId, UUID lessonId) {
        log.info("Completing lesson: studentId={}, lessonId={}", studentId, lessonId);

        // 1. Lấy bản ghi tiến độ bài học của học viên
        LessonProgress lessonProgress = lessonProgressRepository.findByStudentIdAndLessonId(studentId, lessonId)
                .orElseThrow(() -> new EnrollmentException(EnrollmentErrorCode.NOT_ENROLLED));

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
    @Transactional(readOnly = true)
    public Page<MyEnrollmentItemResponse> getMyEnrollments(UUID studentId, EnrollmentStatus status, Pageable pageable) {
        log.info("Fetching my enrollments: studentId={}, status={}, page={}", studentId, status, pageable.getPageNumber());
        
        // 1. Phân trang lấy các lượt ghi danh (có lọc theo trạng thái nếu có truyền vào)
        Page<Enrollment> enrollmentPage = (status != null)
            ? enrollmentRepository.findByStudentIdAndStatus(studentId, status, pageable)
            : enrollmentRepository.findByStudentId(studentId, pageable);
        
        // 2. Chuyển đổi từng Enrollment sang DTO kèm thông tin bài học gần nhất để vẽ nút "Học tiếp"
        return enrollmentPage.map(enrollment -> {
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

            return MyEnrollmentItemResponse.builder()
                    .enrollmentId(enrollment.getId())
                    .courseId(enrollment.getCourseId())
                    .status(enrollment.getStatus())
                    .progressPercent(enrollment.getProgressPercent())
                    .enrolledAt(enrollment.getCreatedAt())
                    .lastAccessedAt(enrollment.getLastAccessedAt())
                    .lastLesson(lastLesson)
                    .certificate(null)
                    .build();
        });
    }

    @Override 
    @Transactional(readOnly = true)
    public CertificateResponse getCertificate(UUID certificateUuid) {
        log.info("Fetching certificate verification: certificateUuid={}", certificateUuid);

        // 1. Tìm bản ghi chứng chỉ theo mã UUID công khai
        Certificate cert = certificateRepository.findByCertificateUuid(certificateUuid)
            .orElseThrow(() -> new EnrollmentException(EnrollmentErrorCode.CERTIFICATE_NOT_FOUND));

        // 2. Nếu trạng thái PDF đã READY thì tạo link tải
        String downloadUrl = null;
        if (cert.getPdfStatus() == CertificatePdfStatus.READY && cert.getPdfS3Key() != null) {
            downloadUrl = "/api/v1/certificates/" + cert.getCertificateUuid() + "/download";
        }

        // 3. Trả về thông tin văn bằng
        return CertificateResponse.builder()
                .certificateUuid(cert.getCertificateUuid())
                .courseId(cert.getCourseId())
                .courseTitle(cert.getCourseTitle())
                .studentId(cert.getStudentId())
                .studentName(cert.getStudentName())
                .issuedAt(cert.getIssuedAt())
                .pdfStatus(cert.getPdfStatus())
                .downloadUrl(downloadUrl)
                .build();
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
}