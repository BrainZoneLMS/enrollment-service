package com.brainzone.enrollment.dto.request;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import com.brainzone.enrollment.enums.LessonType;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class OfflineProgressSyncRequest {
    @NotNull(message = "Mã khóa học không được để trống")
    private UUID courseId;

    private String deviceId;

    @NotEmpty(message = "Danh sách đồng bộ không được rỗng")
    @Size(min = 1, max = 50, message = "Số lượng bài học đồng bộ một lần từ 1 đến 50 bài")
    @Valid
    private List<SyncItem> syncItems;

    @Getter
    @Setter
    public static class SyncItem {
        @NotNull(message = "Mã bài học không được để trống")
        private UUID lessonId;

        private LessonType lessonType;

        private Integer lastPositionSeconds;

        private Integer durationSeconds;

        private Boolean isCompleted; //for reading mode

        private OffsetDateTime clientTimestamp;
    }
}