package com.brainzone.enrollment.service;

import com.brainzone.enrollment.dto.request.CreateLessonNoteRequest;
import com.brainzone.enrollment.dto.request.UpdateLessonNoteRequest;
import com.brainzone.enrollment.dto.response.LessonNoteResponse;
import com.brainzone.enrollment.enums.LessonType;

import java.util.List;
import java.util.UUID;

public interface LessonNoteService {

    LessonNoteResponse createNote(UUID studentId, CreateLessonNoteRequest request);

    List<LessonNoteResponse> getMyNotes(UUID studentId, UUID courseId, UUID lessonId, LessonType lessonType);

    LessonNoteResponse updateNote(UUID studentId, UUID noteId, UpdateLessonNoteRequest request);

    void deleteNote(UUID studentId, UUID noteId);
}
