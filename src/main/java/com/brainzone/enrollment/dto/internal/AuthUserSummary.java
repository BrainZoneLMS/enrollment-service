package com.brainzone.enrollment.dto.internal;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

import java.util.UUID;

@JsonIgnoreProperties(ignoreUnknown = true)
public record AuthUserSummary(
        UUID userId,
        String fullName,
        String userName,
        String email
) {
    public String resolvedDisplayName() {
        if (fullName != null && !fullName.isBlank()) {
            return fullName.trim();
        }
        if (userName != null && !userName.isBlank()) {
            return userName.trim();
        }
        return null;
    }
}
