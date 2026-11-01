package com.brainzone.enrollment.dto.request;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;
import lombok.*;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EnrollCourseRequest {
    @NotNull(message = "courseId không được để trống")
    private UUID courseId;

    //Cho phép truyền studentId trực tiếp khi test local (nếu chưa qua Gateway)
    private UUID studentId;

    //Chế độ học tuần tự (Sequential) hay tự do
    @Builder.Default
    private Boolean isSequential = false;
}