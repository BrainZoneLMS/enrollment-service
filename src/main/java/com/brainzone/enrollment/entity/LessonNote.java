package com.brainzone.enrollment.entity;

import com.brainzone.enrollment.enums.LessonType;
import jakarta.persistence.*;
import lombok.*;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "lesson_notes")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class LessonNote {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "id", updatable = false, nullable = false)
    private UUID id;

    @Column(name = "student_id", nullable = false)
    private UUID studentId;

    @Column(name = "course_id", nullable = false)
    private UUID courseId;

    @Column(name = "lesson_id", nullable = false)
    private UUID lessonId;

    @Enumerated(EnumType.STRING)
    @Column(name = "lesson_type", nullable = false, length = 20)
    private LessonType lessonType;

    @Column(name = "timestamp_seconds")
    private Integer timestampSeconds;

    @Column(name = "content", nullable = false, columnDefinition = "TEXT")
    private String content;

    @Column(name = "course_title", length = 255)
    private String courseTitle;

    @Column(name = "lesson_title", length = 255)
    private String lessonTitle;

    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    @PrePersist
    protected void onCreate() {
        OffsetDateTime now = OffsetDateTime.now();
        if (this.createdAt == null) {
            this.createdAt = now;
        }
        this.updatedAt = now;
        if (this.lessonType == LessonType.READING) {
            this.timestampSeconds = null;
        } else if (this.timestampSeconds == null || this.timestampSeconds < 0) {
            this.timestampSeconds = 0;
        }
    }

    @PreUpdate
    protected void onUpdate() {
        this.updatedAt = OffsetDateTime.now();
        if (this.lessonType == LessonType.READING) {
            this.timestampSeconds = null;
        } else if (this.timestampSeconds == null || this.timestampSeconds < 0) {
            this.timestampSeconds = 0;
        }
    }
}
