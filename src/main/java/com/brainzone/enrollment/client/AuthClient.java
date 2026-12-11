package com.brainzone.enrollment.client;

import com.brainzone.enrollment.dto.internal.AuthUserSummary;
import com.brainzone.enrollment.dto.response.ApiResponse;
import org.springframework.cloud.openfeign.FeignClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@FeignClient(name = "auth-service", url = "${services.auth.url:http://localhost:8081}")
public interface AuthClient {

    @GetMapping("/internal/users/{userId}")
    ApiResponse<AuthUserSummary> getUserById(@PathVariable("userId") UUID userId);

    @PostMapping("/internal/users/batch")
    ApiResponse<List<AuthUserSummary>> getUsersBatch(@RequestBody Map<String, Object> request);
}
