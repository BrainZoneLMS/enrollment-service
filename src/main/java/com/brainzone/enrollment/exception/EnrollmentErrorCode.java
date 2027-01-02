package com.brainzone.enrollment.exception;

import org.springframework.http.HttpStatus;

public enum EnrollmentErrorCode {
    // 400 Bad Request
    COURSE_NOT_PUBLISHED(HttpStatus.BAD_REQUEST, "Course Not Published", "Khóa học chưa ở trạng thái Published, không thể ghi danh."),
    INVALID_SYNC_PAYLOAD(HttpStatus.BAD_REQUEST, "Invalid Sync Payload", "Dữ liệu đồng bộ offline không hợp lệ hoặc vượt quá giới hạn 50 phần tử."),
    INVALID_NOTE_PAYLOAD(HttpStatus.BAD_REQUEST, "Invalid Note Payload", "Nội dung ghi chú không hợp lệ."),
    
    // 403 Forbidden
    NOT_ENROLLED(HttpStatus.FORBIDDEN, "Not Enrolled", "Học viên chưa ghi danh khóa học và bài học không mở học thử."),
    LESSON_LOCKED(HttpStatus.FORBIDDEN, "Lesson Locked", "Bài học bị khóa do chưa hoàn thành bài học trước trong chế độ học tuần tự."),
    QUIZ_LOCKED(HttpStatus.FORBIDDEN, "Quiz Locked", "Bài thi Quiz bị khóa do chưa hoàn thành bài học/quiz trước theo tiến trình tuần tự."),
    FORBIDDEN_OPERATION(HttpStatus.FORBIDDEN, "Forbidden Operation", "Cố tình truy cập hoặc chỉnh sửa dữ liệu của học viên khác."),

    // 404 Not Found
    LESSON_NOT_FOUND(HttpStatus.NOT_FOUND, "Lesson Not Found", "Không tìm thấy mã bài học trong đề cương khóa học."),
    NOTE_NOT_FOUND(HttpStatus.NOT_FOUND, "Note Not Found", "Không tìm thấy ghi chú bài học."),
    CERTIFICATE_NOT_FOUND(HttpStatus.NOT_FOUND, "Certificate Not Found", "Mã chứng chỉ UUID tra cứu không tồn tại trên hệ thống."),

    // 409 Conflict
    STREAM_TAKEN_OVER(HttpStatus.CONFLICT, "Stream Taken Over", "Tài khoản của bạn đang phát video trên một thiết bị khác."),
    ALREADY_ENROLLED(HttpStatus.CONFLICT, "Already Enrolled", "Học viên đã ghi danh khóa học này trước đó."),

    // 422 Unprocessable Entity
    COURSE_INCOMPLETE(HttpStatus.UNPROCESSABLE_ENTITY, "Course Incomplete", "Chưa hoàn thành 100% bài học và bài thi để nâng cấp chứng chỉ."),

    // 503 Service Unavailable
    COURSE_SERVICE_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "Course Service Unavailable", "Không thể kết nối đến Course Service."),
    CIRCUIT_BREAKER_OPEN(HttpStatus.SERVICE_UNAVAILABLE, "Circuit Breaker Open", "Circuit Breaker của Resilience4j đang mở, ngắt kết nối tạm thời.");

    private final HttpStatus httpStatus;
    private final String title;
    private final String defaultMessage;

    EnrollmentErrorCode(HttpStatus httpStatus, String title, String defaultMessage) {
        this.httpStatus = httpStatus;
        this.title = title;
        this.defaultMessage = defaultMessage;
    }

    public HttpStatus geHttpStatus() {
        return httpStatus;
    }

    public String getTitle() {
        return title;
    }

    public String getDefaultMessage() {
        return defaultMessage;
    }
}