package com.brainzone.enrollment.controller.internal;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.web.servlet.MockMvc;

import com.brainzone.enrollment.dto.response.EnrollmentCheckResponse;
import com.brainzone.enrollment.service.EnrollmentService;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(EnrollmentInternalController.class)
class EnrollmentInternalControllerTest {

    @Autowired 
    private MockMvc mockMvc;

    @MockBean
    private EnrollmentService enrollmentService;

    @Test
    @DisplayName("GET /internal/enrollments/check - Trả về 200 OK và Mock DTO hợp lệ")
    void checkEnrollment_ShouldReturn200AndValidDto() throws Exception {
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();

        EnrollmentCheckResponse mockResponse = new EnrollmentCheckResponse(
                true,
                "ACTIVE",
                new BigDecimal("100.00"),
                true,
                null,
                Instant.now()
        );

        when(enrollmentService.checkEnrollment(eq(studentId), eq(courseId), any()))
                .thenReturn(mockResponse);

        mockMvc.perform(get("/internal/enrollments/check")
                .param("studentId", studentId.toString())
                .param("courseId", courseId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isEnrolled").value(true))
                .andExpect(jsonPath("$.enrollmentStatus").value("ACTIVE"))
                .andExpect(jsonPath("$.isUnlocked").value(true));
    }
}