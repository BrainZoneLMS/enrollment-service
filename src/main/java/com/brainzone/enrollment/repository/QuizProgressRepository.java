package com.brainzone.enrollment.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.brainzone.enrollment.entity.QuizProgress;

@Repository
public interface QuizProgressRepository extends JpaRepository<QuizProgress, UUID> {
    // 1. Lấy toàn bộ quiz của khóa học theo thứ tự tăng dần
    List<QuizProgress> findByEnrollmentIdOrderByItemOrderAsc(UUID enrollmentId);

    // 2. Tìm bản ghi tiến độ của một bài quiz cụ thể trong lượt ghi danh
    Optional<QuizProgress> findByEnrollmentIdAndQuizId(UUID enrollmentId, UUID quizId);
}