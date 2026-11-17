package com.brainzone.enrollment.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class PlaybackSessionRequest {
    @NotBlank(message = "Thiết bị xem không được để trống")
    private String deviceId;
}