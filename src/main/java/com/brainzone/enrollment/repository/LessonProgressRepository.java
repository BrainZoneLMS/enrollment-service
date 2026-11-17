package com.brainzone.enrollment.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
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

    // Tìm bài học liền kề tiếp theo theo thứ tự tăng dần
    Optional<LessonProgress> findFirstByEnrollmentIdAndLessonOrderGreaterThanOrderByLessonOrderAsc(
        UUID enrollmentId,
        Integer lessonOrder
    );
}