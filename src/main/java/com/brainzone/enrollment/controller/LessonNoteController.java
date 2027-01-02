package com.brainzone.enrollment.controller;

import com.brainzone.enrollment.dto.request.CreateLessonNoteRequest;
import com.brainzone.enrollment.dto.request.UpdateLessonNoteRequest;
import com.brainzone.enrollment.dto.response.ApiResponse;
import com.brainzone.enrollment.dto.response.LessonNoteResponse;
import com.brainzone.enrollment.enums.LessonType;
import com.brainzone.enrollment.service.LessonNoteService;
import com.lms.common.context.UserContextHolder;
import com.lms.common.enums.ErrorCode;
import com.lms.common.exception.UnauthorizedException;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/me/notes")
@RequiredArgsConstructor
public class LessonNoteController {

    private final LessonNoteService lessonNoteService;

    @GetMapping
    public ResponseEntity<ApiResponse<List<LessonNoteResponse>>> getMyNotes(
            @RequestParam(required = false) UUID courseId,
            @RequestParam(required = false) UUID lessonId,
            @RequestParam(required = false) LessonType lessonType
    ) {
        UUID studentId = requireCurrentUserId();
        List<LessonNoteResponse> notes = lessonNoteService.getMyNotes(studentId, courseId, lessonId, lessonType);
        return ResponseEntity.ok(ApiResponse.ok(notes));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<LessonNoteResponse>> createNote(
            @RequestBody @Valid CreateLessonNoteRequest request
    ) {
        UUID studentId = requireCurrentUserId();
        LessonNoteResponse created = lessonNoteService.createNote(studentId, request);
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.ok(created));
    }

    @PutMapping("/{noteId}")
    public ResponseEntity<ApiResponse<LessonNoteResponse>> updateNote(
            @PathVariable UUID noteId,
            @RequestBody @Valid UpdateLessonNoteRequest request
    ) {
        UUID studentId = requireCurrentUserId();
        LessonNoteResponse updated = lessonNoteService.updateNote(studentId, noteId, request);
        return ResponseEntity.ok(ApiResponse.ok(updated));
    }

    @DeleteMapping("/{noteId}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> deleteNote(
            @PathVariable UUID noteId
    ) {
        UUID studentId = requireCurrentUserId();
        lessonNoteService.deleteNote(studentId, noteId);
        return ResponseEntity.ok(ApiResponse.ok(Map.of("deleted", true, "noteId", noteId)));
    }

    private UUID requireCurrentUserId() {
        UUID userId = UserContextHolder.getUserIdAsUuid();
        if (userId == null) {
            throw new UnauthorizedException(ErrorCode.UNAUTHORIZED, "Yêu cầu đăng nhập");
        }
        return userId;
    }
}
