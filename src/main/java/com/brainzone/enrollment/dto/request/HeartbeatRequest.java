package com.brainzone.enrollment.dto.request;

import java.util.UUID;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class HeartbeatRequest {
    @NotNull(message = "SessionId không được để trống")
    private UUID sessionId;

    @NotBlank(message = "DeviceId không được để trống")
    private String deviceId;

    @NotNull(message = "Vị trí xem hiện tại không được để trống")
    @Min(value = 0, message = "Vị trí xem không được âm")
    private Integer currentPositionSeconds;

    @NotNull(message = "Thời lượng video không được để trống")
    @Min(value = 1, message = "Thời lượng video phải lớn hơn 0")
    private Integer durationSeconds;
}