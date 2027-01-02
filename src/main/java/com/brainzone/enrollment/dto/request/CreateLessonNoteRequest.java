package com.brainzone.enrollment.dto.request;

import com.brainzone.enrollment.enums.LessonType;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class CreateLessonNoteRequest {

    @NotNull(message = "Mã khóa học không được để trống")
    private UUID courseId;

    @NotNull(message = "Mã bài học không được để trống")
    private UUID lessonId;

    @NotNull(message = "Loại bài học (VIDEO hoặc READING) không được để trống")
    private LessonType lessonType;

    @Min(value = 0, message = "Mốc thời gian video không được âm")
    private Integer timestampSeconds;

    @NotBlank(message = "Nội dung ghi chú không được để trống")
    @Size(max = 2000, message = "Nội dung ghi chú tối đa 2000 ký tự")
    private String content;

    @Size(max = 255)
    private String courseTitle;

    @Size(max = 255)
    private String lessonTitle;
}
