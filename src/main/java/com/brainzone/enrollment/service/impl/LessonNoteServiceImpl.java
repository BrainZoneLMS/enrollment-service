package com.brainzone.enrollment.service.impl;

import com.brainzone.enrollment.client.CourseGuardClient;
import com.brainzone.enrollment.dto.internal.CourseMetadataResponse;
import com.brainzone.enrollment.dto.internal.CourseStructureResponse;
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

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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

        List<LessonNoteResponse> responses = notes.stream().map(LessonNoteResponse::fromEntity).toList();
        enrichWithCurriculum(responses);
        return responses;
    }

    /**
     * Gắn thông tin Chương / thứ tự bài học theo giáo trình hiện hành (gọi course-service 1 lần cho mỗi khóa học).
     * Fail-open: nếu course-service lỗi, ghi chú vẫn được trả về với các trường giáo trình = null.
     */
    private void enrichWithCurriculum(List<LessonNoteResponse> responses) {
        if (responses.isEmpty()) {
            return;
        }
        Map<UUID, Map<UUID, LessonPosition>> positionsByCourse = new HashMap<>();
        Map<UUID, String> courseTitles = new HashMap<>();

        responses.stream()
                .map(LessonNoteResponse::getCourseId)
                .filter(Objects::nonNull)
                .distinct()
                .forEach(courseId -> {
                    CourseStructureResponse structure = courseGuardClient.getCourseStructureOptional(courseId);
                    if (structure == null) {
                        return;
                    }
                    if (structure.title() != null && !structure.title().isBlank()) {
                        courseTitles.put(courseId, structure.title().trim());
                    }
                    Map<UUID, LessonPosition> positions = new HashMap<>();
                    List<CourseStructureResponse.ChapterStructureResponse> chapters =
                            structure.chapters() != null ? structure.chapters() : List.of();
                    for (int ci = 0; ci < chapters.size(); ci++) {
                        CourseStructureResponse.ChapterStructureResponse chapter = chapters.get(ci);
                        int chapterOrder = chapter.sortOrder() != null ? chapter.sortOrder() : ci + 1;
                        List<CourseStructureResponse.LessonStructureResponse> lessons =
                                chapter.lessons() != null ? chapter.lessons() : List.of();
                        for (int li = 0; li < lessons.size(); li++) {
                            CourseStructureResponse.LessonStructureResponse lesson = lessons.get(li);
                            if (lesson.lessonId() == null) continue;
                            int lessonOrder = lesson.sortOrder() != null ? lesson.sortOrder() : li + 1;
                            positions.put(lesson.lessonId(), new LessonPosition(
                                    chapter.chapterId(), chapter.title(), chapterOrder, lessonOrder, lesson.title()));
                        }
                    }
                    positionsByCourse.put(courseId, positions);
                });

        for (LessonNoteResponse res : responses) {
            String liveCourseTitle = courseTitles.get(res.getCourseId());
            if (liveCourseTitle != null) {
                res.setCourseTitle(liveCourseTitle);
            }
            Map<UUID, LessonPosition> positions = positionsByCourse.get(res.getCourseId());
            if (positions == null) {
                continue; // course-service không phản hồi -> giữ nguyên, inCurriculum = null
            }
            LessonPosition pos = positions.get(res.getLessonId());
            if (pos == null) {
                res.setInCurriculum(false);
                continue;
            }
            res.setInCurriculum(true);
            res.setChapterId(pos.chapterId());
            res.setChapterTitle(pos.chapterTitle());
            res.setChapterOrder(pos.chapterOrder());
            res.setLessonOrder(pos.lessonOrder());
            if (pos.lessonTitle() != null && !pos.lessonTitle().isBlank()) {
                res.setLessonTitle(pos.lessonTitle().trim());
            }
        }
    }

    private record LessonPosition(UUID chapterId, String chapterTitle, int chapterOrder, int lessonOrder, String lessonTitle) {}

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
