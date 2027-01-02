package com.brainzone.enrollment.service.impl;

import com.brainzone.enrollment.client.CourseGuardClient;
import com.brainzone.enrollment.dto.internal.CourseMetadataResponse;
import com.brainzone.enrollment.dto.request.CreateLessonNoteRequest;
import com.brainzone.enrollment.dto.request.UpdateLessonNoteRequest;
import com.brainzone.enrollment.dto.response.LessonNoteResponse;
import com.brainzone.enrollment.entity.LessonNote;
import com.brainzone.enrollment.enums.LessonType;
import com.brainzone.enrollment.exception.EnrollmentErrorCode;
import com.brainzone.enrollment.exception.EnrollmentException;
import com.brainzone.enrollment.repository.LessonNoteRepository;
import com.brainzone.enrollment.service.LessonNoteService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class LessonNoteServiceImpl implements LessonNoteService {

    private final LessonNoteRepository lessonNoteRepository;
    private final CourseGuardClient courseGuardClient;

    @Override
    @Transactional
    public LessonNoteResponse createNote(UUID studentId, CreateLessonNoteRequest request) {
        String trimmedContent = request.getContent() != null ? request.getContent().trim() : "";
        if (trimmedContent.isEmpty()) {
            throw new EnrollmentException(EnrollmentErrorCode.INVALID_NOTE_PAYLOAD, "Nội dung ghi chú không được để trống.");
        }

        LessonType lessonType = request.getLessonType();
        Integer normalizedTimestamp = (lessonType == LessonType.READING)
                ? null
                : Math.max(0, request.getTimestampSeconds() != null ? request.getTimestampSeconds() : 0);

        String resolvedCourseTitle = trimOrNull(request.getCourseTitle());
        if (resolvedCourseTitle == null && request.getCourseId() != null) {
            CourseMetadataResponse meta = courseGuardClient.getCourseMetadataOptional(request.getCourseId());
            if (meta != null && meta.title() != null && !meta.title().isBlank()) {
                resolvedCourseTitle = meta.title().trim();
            }
        }
        String resolvedLessonTitle = trimOrNull(request.getLessonTitle());

        LessonNote note = LessonNote.builder()
                .studentId(studentId)
                .courseId(request.getCourseId())
                .lessonId(request.getLessonId())
                .lessonType(lessonType)
                .timestampSeconds(normalizedTimestamp)
                .content(trimmedContent)
                .courseTitle(resolvedCourseTitle)
                .lessonTitle(resolvedLessonTitle)
                .build();

        LessonNote saved = lessonNoteRepository.save(note);
        log.info("Created lesson note: id={}, studentId={}, courseId={}, lessonId={}, type={}, ts={}",
                saved.getId(), studentId, saved.getCourseId(), saved.getLessonId(), saved.getLessonType(), saved.getTimestampSeconds());
        return LessonNoteResponse.fromEntity(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public List<LessonNoteResponse> getMyNotes(UUID studentId, UUID courseId, UUID lessonId, LessonType lessonType) {
        List<LessonNote> notes;
        if (courseId != null && lessonId != null && lessonType != null) {
            notes = lessonNoteRepository.findByStudentIdAndCourseIdAndLessonIdAndLessonTypeOrderByCreatedAtDesc(
                    studentId, courseId, lessonId, lessonType);
        } else if (courseId != null && lessonId != null) {
            notes = lessonNoteRepository.findByStudentIdAndCourseIdAndLessonIdOrderByCreatedAtDesc(
                    studentId, courseId, lessonId);
        } else if (courseId != null && lessonType != null) {
            notes = lessonNoteRepository.findByStudentIdAndCourseIdAndLessonTypeOrderByCreatedAtDesc(
                    studentId, courseId, lessonType);
        } else if (courseId != null) {
            notes = lessonNoteRepository.findByStudentIdAndCourseIdOrderByCreatedAtDesc(studentId, courseId);
        } else if (lessonId != null) {
            notes = lessonNoteRepository.findByStudentIdAndLessonIdOrderByCreatedAtDesc(studentId, lessonId);
            if (lessonType != null) {
                notes = notes.stream().filter(n -> n.getLessonType() == lessonType).toList();
            }
        } else if (lessonType != null) {
            notes = lessonNoteRepository.findByStudentIdAndLessonTypeOrderByCreatedAtDesc(studentId, lessonType);
        } else {
            notes = lessonNoteRepository.findByStudentIdOrderByCreatedAtDesc(studentId);
        }

        return notes.stream().map(LessonNoteResponse::fromEntity).toList();
    }

    @Override
    @Transactional
    public LessonNoteResponse updateNote(UUID studentId, UUID noteId, UpdateLessonNoteRequest request) {
        String trimmedContent = request.getContent() != null ? request.getContent().trim() : "";
        if (trimmedContent.isEmpty()) {
            throw new EnrollmentException(EnrollmentErrorCode.INVALID_NOTE_PAYLOAD, "Nội dung ghi chú không được để trống.");
        }

        LessonNote existing = lessonNoteRepository.findById(noteId)
                .orElseThrow(() -> new EnrollmentException(EnrollmentErrorCode.NOTE_NOT_FOUND));

        if (!existing.getStudentId().equals(studentId)) {
            throw new EnrollmentException(EnrollmentErrorCode.FORBIDDEN_OPERATION,
                    "Bạn không có quyền chỉnh sửa ghi chú của học viên khác.");
        }

        existing.setContent(trimmedContent);
        LessonNote saved = lessonNoteRepository.save(existing);
        return LessonNoteResponse.fromEntity(saved);
    }

    @Override
    @Transactional
    public void deleteNote(UUID studentId, UUID noteId) {
        LessonNote existing = lessonNoteRepository.findById(noteId)
                .orElseThrow(() -> new EnrollmentException(EnrollmentErrorCode.NOTE_NOT_FOUND));

        if (!existing.getStudentId().equals(studentId)) {
            throw new EnrollmentException(EnrollmentErrorCode.FORBIDDEN_OPERATION,
                    "Bạn không có quyền xóa ghi chú của học viên khác.");
        }

        lessonNoteRepository.delete(existing);
        log.info("Deleted lesson note: id={}, studentId={}", noteId, studentId);
    }

    private String trimOrNull(String value) {
        if (value == null) return null;
        String t = value.trim();
        return t.isEmpty() ? null : t;
    }
}
