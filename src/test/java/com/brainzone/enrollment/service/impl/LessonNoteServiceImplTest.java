package com.brainzone.enrollment.service.impl;

import com.brainzone.enrollment.client.CourseGuardClient;
import com.brainzone.enrollment.dto.request.CreateLessonNoteRequest;
import com.brainzone.enrollment.dto.request.UpdateLessonNoteRequest;
import com.brainzone.enrollment.dto.response.LessonNoteResponse;
import com.brainzone.enrollment.entity.LessonNote;
import com.brainzone.enrollment.enums.LessonType;
import com.brainzone.enrollment.exception.EnrollmentErrorCode;
import com.brainzone.enrollment.exception.EnrollmentException;
import com.brainzone.enrollment.repository.LessonNoteRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class LessonNoteServiceImplTest {

    @Mock
    private LessonNoteRepository lessonNoteRepository;

    private LessonNoteServiceImpl lessonNoteService;

    @BeforeEach
    void setUp() {
        CourseGuardClient stubGuard = new CourseGuardClient(null) {
            @Override
            public com.brainzone.enrollment.dto.internal.CourseMetadataResponse getCourseMetadataOptional(UUID courseId) {
                return null;
            }
        };
        lessonNoteService = new LessonNoteServiceImpl(lessonNoteRepository, stubGuard);
    }

    @Test
    void createNote_ReadingLesson_ForcesTimestampNullEvenIfClientSendsZero() {
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID lessonId = UUID.randomUUID();

        CreateLessonNoteRequest req = CreateLessonNoteRequest.builder()
                .courseId(courseId)
                .lessonId(lessonId)
                .lessonType(LessonType.READING)
                .timestampSeconds(0)
                .content("  Ghi chú bài đọc OOP  ")
                .courseTitle("Java Core 21")
                .lessonTitle("Tóm tắt 4 tính chất OOP")
                .build();

        when(lessonNoteRepository.save(any(LessonNote.class))).thenAnswer(inv -> {
            LessonNote n = inv.getArgument(0);
            n.setId(UUID.randomUUID());
            return n;
        });

        LessonNoteResponse res = lessonNoteService.createNote(studentId, req);

        assertThat(res.getLessonType()).isEqualTo(LessonType.READING);
        assertThat(res.getTimestampSeconds()).isNull();
        assertThat(res.getContent()).isEqualTo("Ghi chú bài đọc OOP");
        assertThat(res.getLessonId()).isEqualTo(lessonId);
    }

    @Test
    void createNote_VideoLesson_PreservesTimestampSeconds() {
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID lessonId = UUID.randomUUID();

        CreateLessonNoteRequest req = CreateLessonNoteRequest.builder()
                .courseId(courseId)
                .lessonId(lessonId)
                .lessonType(LessonType.VIDEO)
                .timestampSeconds(125)
                .content("Đoạn giải thích Polymorphism")
                .courseTitle("Java Core 21")
                .lessonTitle("OOP trong 8 phút")
                .build();

        when(lessonNoteRepository.save(any(LessonNote.class))).thenAnswer(inv -> {
            LessonNote n = inv.getArgument(0);
            n.setId(UUID.randomUUID());
            return n;
        });

        LessonNoteResponse res = lessonNoteService.createNote(studentId, req);

        assertThat(res.getLessonType()).isEqualTo(LessonType.VIDEO);
        assertThat(res.getTimestampSeconds()).isEqualTo(125);
        assertThat(res.getContent()).isEqualTo("Đoạn giải thích Polymorphism");
    }

    @Test
    void updateNote_AnotherStudent_ThrowsForbidden() {
        UUID ownerId = UUID.randomUUID();
        UUID otherStudentId = UUID.randomUUID();
        UUID noteId = UUID.randomUUID();

        LessonNote existing = LessonNote.builder()
                .id(noteId)
                .studentId(ownerId)
                .courseId(UUID.randomUUID())
                .lessonId(UUID.randomUUID())
                .lessonType(LessonType.READING)
                .content("Original")
                .build();

        when(lessonNoteRepository.findById(noteId)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> lessonNoteService.updateNote(otherStudentId, noteId, new UpdateLessonNoteRequest("Hacked")))
                .isInstanceOf(EnrollmentException.class)
                .extracting("errorCode")
                .isEqualTo(EnrollmentErrorCode.FORBIDDEN_OPERATION);
    }

    @Test
    void deleteNote_AnotherStudent_ThrowsForbidden() {
        UUID ownerId = UUID.randomUUID();
        UUID otherStudentId = UUID.randomUUID();
        UUID noteId = UUID.randomUUID();

        LessonNote existing = LessonNote.builder()
                .id(noteId)
                .studentId(ownerId)
                .courseId(UUID.randomUUID())
                .lessonId(UUID.randomUUID())
                .lessonType(LessonType.VIDEO)
                .timestampSeconds(45)
                .content("Mine")
                .build();

        when(lessonNoteRepository.findById(noteId)).thenReturn(Optional.of(existing));

        assertThatThrownBy(() -> lessonNoteService.deleteNote(otherStudentId, noteId))
                .isInstanceOf(EnrollmentException.class)
                .extracting("errorCode")
                .isEqualTo(EnrollmentErrorCode.FORBIDDEN_OPERATION);
        verify(lessonNoteRepository, never()).delete(any());
    }

    @Test
    void getMyNotes_FiltersByCourseAndLesson() {
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID lessonId = UUID.randomUUID();

        LessonNote readingNote = LessonNote.builder()
                .id(UUID.randomUUID())
                .studentId(studentId)
                .courseId(courseId)
                .lessonId(lessonId)
                .lessonType(LessonType.READING)
                .timestampSeconds(null)
                .content("Reading note")
                .build();

        when(lessonNoteRepository.findByStudentIdAndCourseIdAndLessonIdOrderByCreatedAtDesc(studentId, courseId, lessonId))
                .thenReturn(List.of(readingNote));

        List<LessonNoteResponse> list = lessonNoteService.getMyNotes(studentId, courseId, lessonId, null);
        assertThat(list).hasSize(1);
        assertThat(list.get(0).getTimestampSeconds()).isNull();
        assertThat(list.get(0).getLessonType()).isEqualTo(LessonType.READING);
    }
}
