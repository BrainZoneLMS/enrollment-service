package com.brainzone.enrollment.service.impl;

import com.brainzone.enrollment.client.CourseGuardClient;
import com.brainzone.enrollment.dto.internal.CourseStructureResponse;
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
    private CourseStructureResponse stubCourseStructure;

    @BeforeEach
    void setUp() {
        stubCourseStructure = null;
        CourseGuardClient stubGuard = new CourseGuardClient(null) {
            @Override
            public com.brainzone.enrollment.dto.internal.CourseMetadataResponse getCourseMetadataOptional(UUID courseId) {
                return null;
            }

            @Override
            public CourseStructureResponse getCourseStructureOptional(UUID courseId) {
                return stubCourseStructure;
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
                .isEqualTo(EnrollmentErrorCode.FORBIDDEN_OPERATION.name());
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
                .isEqualTo(EnrollmentErrorCode.FORBIDDEN_OPERATION.name());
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
        assertThat(list.get(0).getInCurriculum()).isNull();
    }

    @Test
    void getMyNotes_EnrichesChapterAndLessonOrderFromCourseStructure() {
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        UUID chapterId = UUID.randomUUID();
        UUID lessonId = UUID.randomUUID();
        UUID removedLessonId = UUID.randomUUID();

        stubCourseStructure = new CourseStructureResponse(
                courseId,
                "Java Core 21 Live",
                "FLEXIBLE",
                1,
                1,
                600,
                List.of(new CourseStructureResponse.ChapterStructureResponse(
                        chapterId,
                        "Chương 1: Nền tảng OOP",
                        1,
                        List.of(new CourseStructureResponse.LessonStructureResponse(
                                lessonId,
                                "Bài 1: OOP trong 8 phút",
                                "VIDEO",
                                2,
                                480,
                                true
                        ))
                ))
        );

        LessonNote activeNote = LessonNote.builder()
                .id(UUID.randomUUID())
                .studentId(studentId)
                .courseId(courseId)
                .lessonId(lessonId)
                .lessonType(LessonType.VIDEO)
                .timestampSeconds(30)
                .content("Note bài hiện hành")
                .build();
        LessonNote removedNote = LessonNote.builder()
                .id(UUID.randomUUID())
                .studentId(studentId)
                .courseId(courseId)
                .lessonId(removedLessonId)
                .lessonType(LessonType.READING)
                .content("Note bài đã xóa")
                .build();

        when(lessonNoteRepository.findByStudentIdOrderByCreatedAtDesc(studentId))
                .thenReturn(List.of(activeNote, removedNote));

        List<LessonNoteResponse> list = lessonNoteService.getMyNotes(studentId, null, null, null);
        assertThat(list).hasSize(2);

        LessonNoteResponse enriched = list.get(0);
        assertThat(enriched.getCourseTitle()).isEqualTo("Java Core 21 Live");
        assertThat(enriched.getChapterId()).isEqualTo(chapterId);
        assertThat(enriched.getChapterTitle()).isEqualTo("Chương 1: Nền tảng OOP");
        assertThat(enriched.getChapterOrder()).isEqualTo(1);
        assertThat(enriched.getLessonOrder()).isEqualTo(2);
        assertThat(enriched.getLessonTitle()).isEqualTo("Bài 1: OOP trong 8 phút");
        assertThat(enriched.getInCurriculum()).isTrue();

        LessonNoteResponse stale = list.get(1);
        assertThat(stale.getInCurriculum()).isFalse();
        assertThat(stale.getChapterId()).isNull();
    }
}
