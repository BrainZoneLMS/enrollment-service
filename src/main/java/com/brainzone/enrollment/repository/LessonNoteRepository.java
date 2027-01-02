package com.brainzone.enrollment.repository;

import com.brainzone.enrollment.entity.LessonNote;
import com.brainzone.enrollment.enums.LessonType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

@Repository
public interface LessonNoteRepository extends JpaRepository<LessonNote, UUID> {

    List<LessonNote> findByStudentIdOrderByCreatedAtDesc(UUID studentId);

    List<LessonNote> findByStudentIdAndLessonTypeOrderByCreatedAtDesc(UUID studentId, LessonType lessonType);

    List<LessonNote> findByStudentIdAndCourseIdOrderByCreatedAtDesc(UUID studentId, UUID courseId);

    List<LessonNote> findByStudentIdAndCourseIdAndLessonTypeOrderByCreatedAtDesc(
            UUID studentId, UUID courseId, LessonType lessonType);

    List<LessonNote> findByStudentIdAndCourseIdAndLessonIdOrderByCreatedAtDesc(
            UUID studentId, UUID courseId, UUID lessonId);

    List<LessonNote> findByStudentIdAndCourseIdAndLessonIdAndLessonTypeOrderByCreatedAtDesc(
            UUID studentId, UUID courseId, UUID lessonId, LessonType lessonType);

    List<LessonNote> findByStudentIdAndLessonIdOrderByCreatedAtDesc(UUID studentId, UUID lessonId);
}
