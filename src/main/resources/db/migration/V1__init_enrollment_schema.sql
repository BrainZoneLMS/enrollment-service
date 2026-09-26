-- ============================================================================
-- Flyway Database Migration: V1__init_enrollment_schema.sql
-- Service  : Enrollment & Progress Service (DES-SRV-04)
-- Database : enrollment_db (PostgreSQL 16+)
-- Reference: DES-SRV-04_Enrollment_Service.dbml & DES-SRV-04_Enrollment_Service.md
-- ============================================================================

-- 0. HẠ TẦNG MỞ RỘNG (EXTENSIONS)
CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- ============================================================================
-- 1. QUẢN LÝ GHI DANH KHÓA HỌC (Aggregate Root)
-- ============================================================================
CREATE TABLE enrollments (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    student_id UUID NOT NULL,
    course_id UUID NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    progress_percent NUMERIC(5, 2) NOT NULL DEFAULT 0.00,
    is_sequential BOOLEAN NOT NULL DEFAULT FALSE,
    version INTEGER NOT NULL DEFAULT 0,
    last_accessed_at TIMESTAMPTZ,
    completed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT idx_enrollments_student_course UNIQUE (student_id, course_id),
    CONSTRAINT chk_enrollments_status CHECK (status IN ('ACTIVE', 'COMPLETED', 'CANCELLED')),
    CONSTRAINT chk_enrollments_progress_percent CHECK (progress_percent >= 0.00 AND progress_percent <= 100.00)
);

COMMENT ON TABLE enrollments IS 'Quản lý vòng đời và trạng thái ghi danh khóa học (Aggregate Root)';
COMMENT ON COLUMN enrollments.id IS 'Khóa chính UUID định danh lượt ghi danh';
COMMENT ON COLUMN enrollments.student_id IS 'Logic FK -> auth_db.users (Học viên ghi danh)';
COMMENT ON COLUMN enrollments.course_id IS 'Logic FK -> course_db.courses (Khóa học ghi danh)';
COMMENT ON COLUMN enrollments.status IS 'Trạng thái: ACTIVE, COMPLETED, CANCELLED';
COMMENT ON COLUMN enrollments.progress_percent IS 'Tiến độ tổng thể 0.00 đến 100.00';
COMMENT ON COLUMN enrollments.is_sequential IS 'Chế độ học tuần tự (UC-STU-04, FR-ENROLL-02; true = Sequential, false = Flexible)';
COMMENT ON COLUMN enrollments.version IS 'Phiên bản khóa lạc quan (Optimistic Locking @Version)';
COMMENT ON COLUMN enrollments.last_accessed_at IS 'Mốc thời gian học viên truy cập học gần nhất';
COMMENT ON COLUMN enrollments.completed_at IS 'Thời điểm hoàn thành toàn bộ khóa học';
COMMENT ON COLUMN enrollments.created_at IS 'Thời điểm ghi danh khóa học';
COMMENT ON COLUMN enrollments.updated_at IS 'Thời điểm cập nhật trạng thái tiến độ';

CREATE INDEX idx_enrollments_student_status ON enrollments (student_id, status);
CREATE INDEX idx_enrollments_course_status ON enrollments (course_id, status);

-- ============================================================================
-- 2. TIẾN ĐỘ BÀI HỌC (Video & Reading)
-- ============================================================================
CREATE TABLE lesson_progress (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    enrollment_id UUID NOT NULL,
    student_id UUID NOT NULL,
    course_id UUID NOT NULL,
    chapter_id UUID,
    lesson_id UUID NOT NULL,
    lesson_order INTEGER NOT NULL DEFAULT 0,
    lesson_type VARCHAR(20) NOT NULL DEFAULT 'VIDEO',
    status VARCHAR(20) NOT NULL DEFAULT 'NOT_STARTED',
    last_position_seconds INTEGER NOT NULL DEFAULT 0,
    watched_seconds INTEGER NOT NULL DEFAULT 0,
    duration_seconds INTEGER NOT NULL DEFAULT 0,
    completed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_lesson_progress_enrollment FOREIGN KEY (enrollment_id) 
        REFERENCES enrollments(id) ON DELETE CASCADE,
    CONSTRAINT idx_lesson_progress_enroll_lesson UNIQUE (enrollment_id, lesson_id),
    CONSTRAINT chk_lesson_progress_lesson_type CHECK (lesson_type IN ('VIDEO', 'READING')),
    CONSTRAINT chk_lesson_progress_status CHECK (status IN ('NOT_STARTED', 'IN_PROGRESS', 'COMPLETED')),
    CONSTRAINT chk_lesson_progress_last_pos CHECK (last_position_seconds >= 0),
    CONSTRAINT chk_lesson_progress_watched_sec CHECK (watched_seconds >= 0),
    CONSTRAINT chk_lesson_progress_duration_sec CHECK (duration_seconds >= 0)
);

COMMENT ON TABLE lesson_progress IS 'Ghi nhận chi tiết tiến độ học tập từng bài học (Video & Reading)';
COMMENT ON COLUMN lesson_progress.id IS 'Khóa chính định danh bản ghi tiến độ';
COMMENT ON COLUMN lesson_progress.enrollment_id IS 'Khóa ngoại tham chiếu bảng enrollments.id (CASCADE)';
COMMENT ON COLUMN lesson_progress.student_id IS 'Mã học viên (denormalize để query nhanh)';
COMMENT ON COLUMN lesson_progress.course_id IS 'Mã khóa học (denormalize)';
COMMENT ON COLUMN lesson_progress.chapter_id IS 'Mã chương mục chứa bài học này';
COMMENT ON COLUMN lesson_progress.lesson_id IS 'Logic FK -> course_db.lessons';
COMMENT ON COLUMN lesson_progress.lesson_order IS 'Thứ tự toàn cục của bài học trong đề cương (sequence_order)';
COMMENT ON COLUMN lesson_progress.lesson_type IS 'Loại bài học: VIDEO, READING';
COMMENT ON COLUMN lesson_progress.status IS 'Trạng thái: NOT_STARTED, IN_PROGRESS, COMPLETED';
COMMENT ON COLUMN lesson_progress.last_position_seconds IS 'Vị trí dừng phát gần nhất (tính bằng giây, CHECK >= 0)';
COMMENT ON COLUMN lesson_progress.watched_seconds IS 'Thời lượng xem tích lũy thực tế chống tua (giây, CHECK >= 0)';
COMMENT ON COLUMN lesson_progress.duration_seconds IS 'Tổng thời lượng bài giảng video (tính bằng giây, CHECK >= 0)';
COMMENT ON COLUMN lesson_progress.completed_at IS 'Mốc thời gian hoàn thành bài học (>= 90%)';
COMMENT ON COLUMN lesson_progress.created_at IS 'Thời điểm khởi tạo bản ghi';
COMMENT ON COLUMN lesson_progress.updated_at IS 'Thời điểm cập nhật heartbeat/tiến độ cuối';

CREATE INDEX idx_lesson_progress_student_lesson ON lesson_progress (student_id, lesson_id);
CREATE INDEX idx_lesson_progress_enroll_order ON lesson_progress (enrollment_id, lesson_order);
-- Partial Index: Tối ưu phục hồi bài học dang dở (UC-STU-09) & HOT updates
CREATE INDEX idx_lesson_progress_resume ON lesson_progress (enrollment_id, updated_at DESC) 
    WHERE status = 'IN_PROGRESS';

-- ============================================================================
-- 3. TIẾN ĐỘ BÀI THI QUIZ (Materialized Read-Model từ QUIZ_SUBMITTED)
-- ============================================================================
CREATE TABLE quiz_progress (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    enrollment_id UUID NOT NULL,
    student_id UUID NOT NULL,
    course_id UUID NOT NULL,
    chapter_id UUID,
    quiz_id UUID NOT NULL,
    item_order INTEGER NOT NULL DEFAULT 0,
    best_score NUMERIC(5, 2) NOT NULL DEFAULT 0.00,
    passed BOOLEAN NOT NULL DEFAULT FALSE,
    attempt_count INTEGER NOT NULL DEFAULT 0,
    last_attempt_id UUID,
    completed_at TIMESTAMPTZ,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT fk_quiz_progress_enrollment FOREIGN KEY (enrollment_id) 
        REFERENCES enrollments(id) ON DELETE CASCADE,
    CONSTRAINT idx_quiz_progress_enroll_quiz UNIQUE (enrollment_id, quiz_id),
    CONSTRAINT chk_quiz_progress_best_score CHECK (best_score >= 0.00),
    CONSTRAINT chk_quiz_progress_attempt_count CHECK (attempt_count >= 0)
);

COMMENT ON TABLE quiz_progress IS 'Tiến độ bài thi trắc nghiệm (Materialized Read-Model từ QUIZ_SUBMITTED)';
COMMENT ON COLUMN quiz_progress.id IS 'Khóa chính bản ghi tiến độ bài thi';
COMMENT ON COLUMN quiz_progress.enrollment_id IS 'Khóa ngoại tham chiếu bảng enrollments.id (CASCADE)';
COMMENT ON COLUMN quiz_progress.student_id IS 'Mã học viên';
COMMENT ON COLUMN quiz_progress.course_id IS 'Mã khóa học';
COMMENT ON COLUMN quiz_progress.chapter_id IS 'Mã chương mục chứa bài quiz (Sequential Lock)';
COMMENT ON COLUMN quiz_progress.quiz_id IS 'Logic FK -> assessment_db.quizzes';
COMMENT ON COLUMN quiz_progress.item_order IS 'Thứ tự toàn cục của bài quiz trong đề cương (sequence_order)';
COMMENT ON COLUMN quiz_progress.best_score IS 'Điểm số cao nhất đạt được qua các lượt làm (CHECK >= 0.00)';
COMMENT ON COLUMN quiz_progress.passed IS 'Đã đạt bài thi theo Passing Score (BR-QUIZ-02)';
COMMENT ON COLUMN quiz_progress.attempt_count IS 'Số lần nộp bài (0 khi vừa ghi danh, CHECK >= 0)';
COMMENT ON COLUMN quiz_progress.last_attempt_id IS 'ID lượt thi gần nhất do Assessment Service phát hành';
COMMENT ON COLUMN quiz_progress.completed_at IS 'Thời điểm đầu tiên bài thi đạt trạng thái passed = true';
COMMENT ON COLUMN quiz_progress.created_at IS 'Thời điểm ghi nhận bản ghi lúc ghi danh';
COMMENT ON COLUMN quiz_progress.updated_at IS 'Thời điểm cập nhật kết quả mới nhất';

CREATE INDEX idx_quiz_progress_student_quiz ON quiz_progress (student_id, quiz_id);
CREATE INDEX idx_quiz_progress_enroll_order ON quiz_progress (enrollment_id, item_order);

-- ============================================================================
-- 4. AUDIT SNAPSHOT HOÀN THÀNH KHÓA HỌC (Analytics Read-Model)
-- ============================================================================
CREATE TABLE course_completions (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    enrollment_id UUID NOT NULL,
    student_id UUID NOT NULL,
    course_id UUID NOT NULL,
    completed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    total_lessons_completed INTEGER NOT NULL,
    total_quizzes_passed INTEGER NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT uk_course_completions_enrollment UNIQUE (enrollment_id),
    CONSTRAINT fk_course_completions_enrollment FOREIGN KEY (enrollment_id) 
        REFERENCES enrollments(id) ON DELETE RESTRICT,
    CONSTRAINT chk_course_completions_lessons CHECK (total_lessons_completed >= 0),
    CONSTRAINT chk_course_completions_quizzes CHECK (total_quizzes_passed >= 0)
);

COMMENT ON TABLE course_completions IS 'Audit Snapshot bất biến & Read Model sự kiện hoàn thành khóa học';
COMMENT ON COLUMN course_completions.id IS 'Khóa chính định danh hoàn thành khóa học';
COMMENT ON COLUMN course_completions.enrollment_id IS 'Khóa ngoại duy nhất tham chiếu enrollments.id (RESTRICT)';
COMMENT ON COLUMN course_completions.student_id IS 'Mã học viên hoàn thành';
COMMENT ON COLUMN course_completions.course_id IS 'Mã khóa học hoàn thành';
COMMENT ON COLUMN course_completions.completed_at IS 'Mốc thời gian hoàn thành chính thức';
COMMENT ON COLUMN course_completions.total_lessons_completed IS 'Số lượng bài học hoàn thành tại thời điểm cấp';
COMMENT ON COLUMN course_completions.total_quizzes_passed IS 'Số lượng bài quiz đã vượt qua';
COMMENT ON COLUMN course_completions.created_at IS 'Thời điểm ghi nhận vào hệ thống';

CREATE INDEX idx_course_completions_course ON course_completions (course_id, completed_at DESC);
CREATE INDEX idx_course_completions_student ON course_completions (student_id);

-- ============================================================================
-- 5. GIẤY CHỨNG NHẬN TỐT NGHIỆP BẤT BIẾN (BR-PROGRESS-03)
-- ============================================================================
CREATE TABLE certificates (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    certificate_uuid UUID NOT NULL DEFAULT gen_random_uuid(),
    enrollment_id UUID NOT NULL,
    student_id UUID NOT NULL,
    course_id UUID NOT NULL,
    student_name VARCHAR(255) NOT NULL,
    course_title VARCHAR(255) NOT NULL,
    issued_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    pdf_s3_key VARCHAR(255),
    pdf_status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    status VARCHAR(20) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,

    CONSTRAINT idx_certificates_uuid UNIQUE (certificate_uuid),
    CONSTRAINT uk_certificates_enrollment UNIQUE (enrollment_id),
    CONSTRAINT fk_certificates_enrollment FOREIGN KEY (enrollment_id) 
        REFERENCES enrollments(id) ON DELETE RESTRICT,
    CONSTRAINT chk_certificates_pdf_status CHECK (pdf_status IN ('PENDING', 'PROCESSING', 'READY', 'FAILED')),
    CONSTRAINT chk_certificates_status CHECK (status IN ('ACTIVE', 'REVOKED'))
);

COMMENT ON TABLE certificates IS 'Giấy chứng nhận hoàn thành khóa học bất biến (BR-PROGRESS-03)';
COMMENT ON COLUMN certificates.id IS 'Khóa chính nội bộ CSDL';
COMMENT ON COLUMN certificates.certificate_uuid IS 'Mã công khai tra cứu chứng chỉ bất biến (UK)';
COMMENT ON COLUMN certificates.enrollment_id IS 'Khóa ngoại liên kết duy nhất enrollments.id (RESTRICT)';
COMMENT ON COLUMN certificates.student_id IS 'Mã học viên được cấp chứng chỉ';
COMMENT ON COLUMN certificates.course_id IS 'Mã khóa học cấp chứng chỉ';
COMMENT ON COLUMN certificates.student_name IS 'Họ tên học viên tại thời điểm cấp chứng chỉ';
COMMENT ON COLUMN certificates.course_title IS 'Tên khóa học tại thời điểm cấp chứng chỉ';
COMMENT ON COLUMN certificates.issued_at IS 'Thời điểm phát hành chứng chỉ bất biến';
COMMENT ON COLUMN certificates.pdf_s3_key IS 'Object Key tĩnh trên MinIO S3 (ví dụ: certificates/550e8400...pdf)';
COMMENT ON COLUMN certificates.pdf_status IS 'Trạng thái sinh PDF: PENDING, PROCESSING, READY, FAILED';
COMMENT ON COLUMN certificates.status IS 'Trạng thái: ACTIVE, REVOKED';
COMMENT ON COLUMN certificates.created_at IS 'Thời điểm lưu bản ghi';
COMMENT ON COLUMN certificates.updated_at IS 'Thời điểm cập nhật';

CREATE INDEX idx_certificates_student ON certificates (student_id);
CREATE INDEX idx_certificates_course ON certificates (course_id);

-- ============================================================================
-- 6. TRANSACTIONAL OUTBOX (ADR-002)
-- ============================================================================
CREATE TABLE outbox_events (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    aggregate_type VARCHAR(50) NOT NULL DEFAULT 'ENROLLMENT',
    aggregate_id UUID NOT NULL,
    event_type VARCHAR(100) NOT NULL,
    payload JSONB NOT NULL,
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    retry_count INTEGER NOT NULL DEFAULT 0,
    last_error TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP,
    processed_at TIMESTAMPTZ,

    CONSTRAINT chk_outbox_events_status CHECK (status IN ('PENDING', 'PROCESSING', 'SENT', 'FAILED')),
    CONSTRAINT chk_outbox_events_retry_count CHECK (retry_count >= 0)
);

COMMENT ON TABLE outbox_events IS 'Transactional Outbox Pattern xuất bản Domain Events (ADR-002)';
COMMENT ON COLUMN outbox_events.id IS 'Khóa chính UUID định danh sự kiện outbox';
COMMENT ON COLUMN outbox_events.aggregate_type IS 'Loại aggregate: ENROLLMENT, CERTIFICATE';
COMMENT ON COLUMN outbox_events.aggregate_id IS 'Mã định danh aggregate: enrollment_id, certificate_id';
COMMENT ON COLUMN outbox_events.event_type IS 'Tên sự kiện domain (ENROLLMENT_CREATED, COURSE_COMPLETED, CERTIFICATE_ISSUED)';
COMMENT ON COLUMN outbox_events.payload IS 'Message Envelope chuẩn 7 trường per ADR-001';
COMMENT ON COLUMN outbox_events.status IS 'Trạng thái: PENDING, PROCESSING, SENT, FAILED';
COMMENT ON COLUMN outbox_events.retry_count IS 'Số lần thử lại xuất bản RabbitMQ chống Poison Message';
COMMENT ON COLUMN outbox_events.last_error IS 'Chi tiết lỗi kỹ thuật khi xuất bản RabbitMQ thất bại';
COMMENT ON COLUMN outbox_events.created_at IS 'Thời điểm ghi bản ghi outbox cùng transaction';
COMMENT ON COLUMN outbox_events.processed_at IS 'Thời điểm publish thành công lên RabbitMQ';

CREATE INDEX idx_outbox_events_status_created ON outbox_events (status, created_at);
-- Partial Index: Tối ưu cho Outbox Poller quét các sự kiện PENDING
CREATE INDEX idx_outbox_events_pending ON outbox_events (created_at) 
    WHERE status = 'PENDING';

-- ============================================================================
-- 7. IDEMPOTENT CONSUMER (ADR-001)
-- ============================================================================
CREATE TABLE consumed_events (
    event_id UUID PRIMARY KEY,
    event_type VARCHAR(100) NOT NULL,
    producer VARCHAR(50) NOT NULL,
    consumed_at TIMESTAMPTZ NOT NULL DEFAULT CURRENT_TIMESTAMP
);

COMMENT ON TABLE consumed_events IS 'Idempotent Consumer Pattern chống xử lý trùng lặp (ADR-001)';
COMMENT ON COLUMN consumed_events.event_id IS 'Khóa chính Idempotency Key UUID của message';
COMMENT ON COLUMN consumed_events.event_type IS 'Tên sự kiện domain đã tiêu thụ (COURSE_UPDATED, QUIZ_SUBMITTED)';
COMMENT ON COLUMN consumed_events.producer IS 'Service phát hành message (course-service, assessment-service)';
COMMENT ON COLUMN consumed_events.consumed_at IS 'Mốc thời gian hoàn tất xử lý idempotency';
