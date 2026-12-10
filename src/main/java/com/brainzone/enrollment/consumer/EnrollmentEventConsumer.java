package com.brainzone.enrollment.consumer;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.brainzone.enrollment.config.RabbitMqConfig;
import com.brainzone.enrollment.entity.ConsumedEvent;
import com.brainzone.enrollment.entity.Enrollment;
import com.brainzone.enrollment.entity.LessonProgress;
import com.brainzone.enrollment.entity.QuizProgress;
import com.brainzone.enrollment.enums.EnrollmentStatus;
import com.brainzone.enrollment.enums.LessonProgressStatus;
import com.brainzone.enrollment.enums.LessonType;
import com.brainzone.enrollment.repository.ConsumedEventRepository;
import com.brainzone.enrollment.repository.EnrollmentRepository;
import com.brainzone.enrollment.repository.LessonProgressRepository;
import com.brainzone.enrollment.repository.QuizProgressRepository;
import com.brainzone.enrollment.service.impl.EnrollmentServiceImpl;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

/**
 * Idempotent RabbitMQ Consumer lắng nghe hàng đợi `enrollment.events.queue` (ADR-001, DES-SRV-04 §6.2):
 * - `assessment.quiz.submitted` (`QUIZ_SUBMITTED`) -> cập nhật `quiz_progress` và tính lại tiến độ khóa học.
 * - `course.content.updated` (`COURSE_UPDATED`) -> đồng bộ delta bài học/quiz cho học viên `ACTIVE`
 *   (tuyệt đối bảo lưu bất biến học viên `COMPLETED` theo BR-PROGRESS-03).
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class EnrollmentEventConsumer {

    public static final String EVENT_QUIZ_SUBMITTED = "QUIZ_SUBMITTED";
    public static final String EVENT_COURSE_UPDATED = "COURSE_UPDATED";

    private final ConsumedEventRepository consumedEventRepository;
    private final EnrollmentRepository enrollmentRepository;
    private final LessonProgressRepository lessonProgressRepository;
    private final QuizProgressRepository quizProgressRepository;
    private final EnrollmentServiceImpl enrollmentService;
    private final ObjectMapper objectMapper;

    @RabbitListener(queues = RabbitMqConfig.ENROLLMENT_EVENTS_QUEUE)
    @Transactional
    public void handleEnrollmentEvent(String rawMessage) {
        JsonNode root;
        try {
            root = objectMapper.readTree(rawMessage);
        } catch (Exception e) {
            log.error("Invalid JSON received on {}: {}", RabbitMqConfig.ENROLLMENT_EVENTS_QUEUE, e.getMessage());
            throw new IllegalArgumentException("Malformed event JSON", e);
        }

        UUID eventId = parseUuid(root.path("eventId").asText(null));
        String eventType = root.path("eventType").asText("");
        String producer = root.path("producer").asText("unknown");
        JsonNode payload = root.path("payload");

        if (eventId == null) {
            log.warn("Received event without valid eventId (type={}), skipping.", eventType);
            return;
        }

        // Idempotent Consumer Pattern (ADR-001): kiểm tra & ghi consumed_events trong cùng DB transaction
        if (consumedEventRepository.existsById(eventId)) {
            log.info("Duplicate event ignored (idempotent): eventId={}, eventType={}", eventId, eventType);
            return;
        }

        consumedEventRepository.save(ConsumedEvent.builder()
                .eventId(eventId)
                .eventType(eventType)
                .producer(producer)
                .build());

        switch (eventType) {
            case EVENT_QUIZ_SUBMITTED -> handleQuizSubmitted(payload);
            case EVENT_COURSE_UPDATED -> handleCourseUpdated(payload);
            default -> log.warn("Ignoring unsupported eventType={} on {}", eventType, RabbitMqConfig.ENROLLMENT_EVENTS_QUEUE);
        }
    }

    private void handleQuizSubmitted(JsonNode payload) {
        UUID studentId = parseUuid(payload.path("studentId").asText(null));
        UUID courseId = parseUuid(payload.path("courseId").asText(null));
        UUID quizId = parseUuid(payload.path("quizId").asText(null));
        UUID attemptId = parseUuid(payload.path("attemptId").asText(null));

        if (studentId == null || courseId == null || quizId == null) {
            log.warn("QUIZ_SUBMITTED missing required IDs: {}", payload);
            return;
        }

        Optional<Enrollment> enrollmentOpt = enrollmentRepository.findByStudentIdAndCourseId(studentId, courseId);
        if (enrollmentOpt.isEmpty() || enrollmentOpt.get().getStatus() == EnrollmentStatus.CANCELLED) {
            log.warn("No active/completed enrollment found for QUIZ_SUBMITTED student={} course={}", studentId, courseId);
            return;
        }

        Enrollment enrollment = enrollmentOpt.get();
        BigDecimal incomingScore = extractScore(payload);
        boolean incomingPassed = payload.path("passed").asBoolean(false);

        QuizProgress quizProgress = quizProgressRepository.findByEnrollmentIdAndQuizId(enrollment.getId(), quizId)
                .orElseGet(() -> QuizProgress.builder()
                        .enrollmentId(enrollment.getId())
                        .studentId(studentId)
                        .courseId(courseId)
                        .quizId(quizId)
                        .itemOrder(0)
                        .bestScore(BigDecimal.ZERO)
                        .passed(false)
                        .attemptCount(0)
                        .build());

        // Bảo lưu Best Score & không bao giờ hạ trạng thái passed = true xuống false
        BigDecimal currentBest = quizProgress.getBestScore() != null ? quizProgress.getBestScore() : BigDecimal.ZERO;
        if (incomingScore != null && incomingScore.compareTo(currentBest) > 0) {
            quizProgress.setBestScore(incomingScore);
        }

        boolean wasPassed = Boolean.TRUE.equals(quizProgress.getPassed());
        if (!wasPassed && incomingPassed) {
            quizProgress.setPassed(true);
            quizProgress.setCompletedAt(OffsetDateTime.now());
        }

        int currentAttempts = quizProgress.getAttemptCount() != null ? quizProgress.getAttemptCount() : 0;
        quizProgress.setAttemptCount(currentAttempts + 1);
        quizProgress.setLastAttemptId(attemptId);
        quizProgressRepository.save(quizProgress);

        // Tính lại % tiến độ toàn diện (lesson + quiz) & kích hoạt Phase 1 chứng chỉ nếu đạt 100%
        enrollmentService.recalculateCourseProgress(enrollment.getId());
        log.info("Processed QUIZ_SUBMITTED for enrollment={} quiz={} passed={} bestScore={}",
                enrollment.getId(), quizId, quizProgress.getPassed(), quizProgress.getBestScore());
    }

    private void handleCourseUpdated(JsonNode payload) {
        UUID courseId = parseUuid(payload.path("courseId").asText(null));
        if (courseId == null) {
            log.warn("COURSE_UPDATED missing courseId: {}", payload);
            return;
        }

        List<UUID> addedLessonIds = readUuidList(payload.path("addedLessonIds"));
        List<UUID> removedLessonIds = readUuidList(payload.path("removedLessonIds"));
        List<UUID> addedQuizIds = readUuidList(payload.path("addedQuizIds"));
        List<UUID> removedQuizIds = readUuidList(payload.path("removedQuizIds"));

        // Grandfathering Rule (BR-PROGRESS-03): CHỈ đồng bộ delta cho học viên đang ACTIVE;
        // tuyệt đối giữ nguyên bất biến học viên đã COMPLETED và chứng chỉ đã cấp!
        List<Enrollment> activeEnrollments = enrollmentRepository.findByCourseIdAndStatus(courseId, EnrollmentStatus.ACTIVE);
        log.info("Syncing COURSE_UPDATED delta for course={} across {} ACTIVE enrollments (addedLessons={}, removedLessons={}, addedQuizzes={}, removedQuizzes={})",
                courseId, activeEnrollments.size(), addedLessonIds.size(), removedLessonIds.size(), addedQuizIds.size(), removedQuizIds.size());

        for (Enrollment enrollment : activeEnrollments) {
            UUID enrollmentId = enrollment.getId();

            if (!removedLessonIds.isEmpty()) {
                lessonProgressRepository.deleteByEnrollmentIdAndLessonIdIn(enrollmentId, removedLessonIds);
            }
            if (!removedQuizIds.isEmpty()) {
                quizProgressRepository.deleteByEnrollmentIdAndQuizIdIn(enrollmentId, removedQuizIds);
            }

            int nextOrder = (int) (lessonProgressRepository.countByEnrollmentId(enrollmentId)
                    + quizProgressRepository.countByEnrollmentId(enrollmentId)) + 1;

            for (UUID lessonId : addedLessonIds) {
                if (!lessonProgressRepository.existsByEnrollmentIdAndLessonId(enrollmentId, lessonId)) {
                    lessonProgressRepository.save(LessonProgress.builder()
                            .enrollmentId(enrollmentId)
                            .studentId(enrollment.getStudentId())
                            .courseId(courseId)
                            .lessonId(lessonId)
                            .lessonOrder(nextOrder++)
                            .lessonType(LessonType.VIDEO)
                            .status(LessonProgressStatus.NOT_STARTED)
                            .durationSeconds(0)
                            .build());
                }
            }

            for (UUID quizId : addedQuizIds) {
                if (!quizProgressRepository.existsByEnrollmentIdAndQuizId(enrollmentId, quizId)) {
                    quizProgressRepository.save(QuizProgress.builder()
                            .enrollmentId(enrollmentId)
                            .studentId(enrollment.getStudentId())
                            .courseId(courseId)
                            .quizId(quizId)
                            .itemOrder(nextOrder++)
                            .bestScore(BigDecimal.ZERO)
                            .passed(false)
                            .attemptCount(0)
                            .build());
                }
            }

            enrollmentService.recalculateCourseProgress(enrollmentId);
        }
    }

    private BigDecimal extractScore(JsonNode payload) {
        if (payload.hasNonNull("bestScore")) {
            return payload.get("bestScore").decimalValue();
        }
        if (payload.hasNonNull("scorePercent")) {
            return payload.get("scorePercent").decimalValue();
        }
        if (payload.hasNonNull("score")) {
            return payload.get("score").decimalValue();
        }
        return BigDecimal.ZERO;
    }

    private List<UUID> readUuidList(JsonNode arrayNode) {
        List<UUID> result = new ArrayList<>();
        if (arrayNode != null && arrayNode.isArray()) {
            for (JsonNode item : arrayNode) {
                UUID parsed = parseUuid(item.asText(null));
                if (parsed != null) {
                    result.add(parsed);
                }
            }
        }
        return result;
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
