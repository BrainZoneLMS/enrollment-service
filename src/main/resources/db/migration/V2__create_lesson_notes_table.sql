-- ============================================================================
-- Flyway Database Migration: V2__create_lesson_notes_table.sql
-- Service  : Enrollment & Progress Service (DES-SRV-04)
-- Database : enrollment_db (PostgreSQL 16+)
-- Purpose  : Ghi chú cá nhân của học viên theo bài học (phân tách Video vs Reading)
-- ============================================================================

CREATE TABLE IF NOT EXISTS lesson_notes (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    student_id UUID NOT NULL,
    course_id UUID NOT NULL,
    lesson_id UUID NOT NULL,
    lesson_type VARCHAR(20) NOT NULL,
    timestamp_seconds INTEGER,
    content TEXT NOT NULL,
    course_title VARCHAR(255),
    lesson_title VARCHAR(255),
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT chk_lesson_notes_lesson_type CHECK (lesson_type IN ('VIDEO', 'READING')),
    CONSTRAINT chk_lesson_notes_timestamp CHECK (
        (lesson_type = 'READING' AND timestamp_seconds IS NULL)
        OR (lesson_type = 'VIDEO' AND timestamp_seconds IS NOT NULL AND timestamp_seconds >= 0)
    )
);

COMMENT ON TABLE lesson_notes IS 'Ghi chú học tập cá nhân theo từng bài học (Video có mốc giây, Reading không có mốc thời gian)';
COMMENT ON COLUMN lesson_notes.timestamp_seconds IS 'Mốc giây của video (NULL bắt buộc đối với bài đọc READING)';

CREATE INDEX IF NOT EXISTS idx_lesson_notes_student_created
    ON lesson_notes (student_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_lesson_notes_student_course
    ON lesson_notes (student_id, course_id, created_at DESC);

CREATE INDEX IF NOT EXISTS idx_lesson_notes_student_lesson
    ON lesson_notes (student_id, lesson_id, created_at DESC);
