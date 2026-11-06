package com.brainzone.enrollment.dto.response;

import java.util.UUID;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
public class PlaybackSessionResponse {
    private UUID lessonId;
    private String playbackUrl;
    private String videoSourceType;
    private Integer lastStopPosition;
    private Integer durationSeconds;
    private UUID sessionId;
    private Integer heartbeatIntervalSeconds;
    private Boolean isFreePreview;

}