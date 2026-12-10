package com.brainzone.enrollment.repository;

import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.brainzone.enrollment.entity.LessonProgress;
import com.brainzone.enrollment.enums.LessonProgressStatus;

@Repository
public interface LessonProgressRepository extends JpaRepository<LessonProgress, UUID> {
    //1. Lấy toàn bộ bài học theo thứ tự tăng dần
    List<LessonProgress> findByEnrollmentIdOrderByLessonOrderAsc(UUID enrollmentId);

    //2. Tìm bài học dang dở đang cập nhật gần nhất
    Optional<LessonProgress> findFirstByEnrollmentIdAndStatusOrderByUpdatedAtDesc(
        UUID enrollmentId,
        LessonProgressStatus status
    );

    Optional<LessonProgress> findByStudentIdAndLessonId(UUID studentId, UUID lessonId);

    // Đếm tổng số bài học của lượt ghi danh
    long countByEnrollmentId(UUID enrollmentId);

    // Đếm số bài học đã hoàn thành
    long countByEnrollmentIdAndStatus(UUID enrollmentId, LessonProgressStatus status);

    // Kiểm tra còn bài học đứng trước nào chưa hoàn thành không (Sequential Lock)
    boolean existsByEnrollmentIdAndLessonOrderLessThanAndStatusNot(
        UUID enrollmentId,
        Integer lessonOrder,
        LessonProgressStatus status
    );

    // Tìm bài học liền kề tiếp theo theo thứ tự tăng dần
    Optional<LessonProgress> findFirstByEnrollmentIdAndLessonOrderGreaterThanOrderByLessonOrderAsc(
        UUID enrollmentId,
        Integer lessonOrder
    );

    boolean existsByEnrollmentIdAndLessonId(UUID enrollmentId, UUID lessonId);

    void deleteByEnrollmentIdAndLessonIdIn(UUID enrollmentId, Collection<UUID> lessonIds);

    // Cập nhật tiến độ Heartbeat nguyên tử đơn điệu (Monotonic GREATEST chống lùi tiến độ & race condition)
    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query(value = """
            UPDATE lesson_progress
            SET watched_seconds = GREATEST(watched_seconds, :candidateWatchedSeconds),
                last_position_seconds = :lastPositionSeconds,
                duration_seconds = CASE
                    WHEN duration_seconds > 0 THEN duration_seconds
                    ELSE :effectiveDurationSeconds
                END,
                status = CASE
                    WHEN status = 'COMPLETED' THEN 'COMPLETED'
                    WHEN :effectiveDurationSeconds > 0
                         AND GREATEST(watched_seconds, :candidateWatchedSeconds) >= (:effectiveDurationSeconds * 0.9)
                    THEN 'COMPLETED'
                    ELSE 'IN_PROGRESS'
                END,
                completed_at = CASE
                    WHEN status = 'COMPLETED' THEN completed_at
                    WHEN :effectiveDurationSeconds > 0
                         AND GREATEST(watched_seconds, :candidateWatchedSeconds) >= (:effectiveDurationSeconds * 0.9)
                    THEN :now
                    ELSE completed_at
                END,
                updated_at = :now
            WHERE id = :id
            """, nativeQuery = true)
    int updateHeartbeatProgressMonotonic(
        @Param("id") UUID id,
        @Param("candidateWatchedSeconds") int candidateWatchedSeconds,
        @Param("lastPositionSeconds") int lastPositionSeconds,
        @Param("effectiveDurationSeconds") int effectiveDurationSeconds,
        @Param("now") OffsetDateTime now
    );
}