package com.brainzone.enrollment.controller.internal;

import java.util.UUID;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(EnrollmentInternalController.class)
class EnrollmentInternalControllerTest{
    @Autowired 
    private MockMvc mockMvc;

    @Test
    @DisplayName("GET /internal/enrollments/check - Trả về 200 OK và Mock DTO hợp lệ")
    void checkEnrollment_ShouldReturn200AndValidDto() throws Exception{
        UUID studentId = UUID.randomUUID();
        UUID courseId = UUID.randomUUID();
        
        mockMvc.perform(get("/internal/enrollments/check")
                .param("studentId", studentId.toString())
                .param("courseId", courseId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.isEnrolled").value(true))
                .andExpect(jsonPath("$.enrollmentStatus").value("ACTIVE"))
                .andExpect(jsonPath("$.isUnlocked").value(true));
    }
}