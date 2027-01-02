package com.brainzone.enrollment.dto.response;

import com.brainzone.enrollment.entity.LessonNote;
import com.brainzone.enrollment.enums.LessonType;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.OffsetDateTime;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LessonNoteResponse {
    private UUID id;
    private UUID studentId;
    private UUID courseId;
    private UUID lessonId;
    private LessonType lessonType;
    private Integer timestampSeconds;
    private String content;
    private String courseTitle;
    private String lessonTitle;

    /** Thông tin giáo trình được enrich lúc đọc từ course-service (null nếu không tra cứu được). */
    private UUID chapterId;
    private String chapterTitle;
    private Integer chapterOrder;
    private Integer lessonOrder;
    /** false khi bài học không còn trong giáo trình hiện tại; null khi chưa xác định (course-service lỗi). */
    private Boolean inCurriculum;

    private OffsetDateTime createdAt;
    private OffsetDateTime updatedAt;

    public static LessonNoteResponse fromEntity(LessonNote entity) {
        return LessonNoteResponse.builder()
                .id(entity.getId())
                .studentId(entity.getStudentId())
                .courseId(entity.getCourseId())
                .lessonId(entity.getLessonId())
                .lessonType(entity.getLessonType())
                .timestampSeconds(entity.getLessonType() == LessonType.READING ? null : entity.getTimestampSeconds())
                .content(entity.getContent())
                .courseTitle(entity.getCourseTitle())
                .lessonTitle(entity.getLessonTitle())
                .createdAt(entity.getCreatedAt())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }
}
