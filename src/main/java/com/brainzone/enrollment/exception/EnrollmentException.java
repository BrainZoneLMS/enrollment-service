package com.brainzone.enrollment.exception;

import org.springframework.http.HttpStatus;

public class EnrollmentException extends RuntimeException {
    private final String errorCode;
    private final HttpStatus httpStatus;
    private final String title;

    public EnrollmentException(EnrollmentErrorCode errorCode) {
        super(errorCode.getDefaultMessage());
        this.errorCode = errorCode.name();
        this.httpStatus = errorCode.geHttpStatus();
        this.title = errorCode.getTitle();
    }

    // Constructor dùng với Enum + Message tùy biến chi tiết
    public EnrollmentException(EnrollmentErrorCode errorCode, String customMessage) {
        super(customMessage);
        this.errorCode = errorCode.name();
        this.httpStatus = errorCode.geHttpStatus();
        this.title = errorCode.getTitle();
    }

    public EnrollmentException(String errorCode, HttpStatus httpStatus, String title, String message) {
        super(message);
        this.errorCode = errorCode;
        this.httpStatus = httpStatus;
        this.title = title;
    }

    public String getErrorCode() {
        return errorCode;
    }

    public HttpStatus getHttpStatus() {
        return httpStatus;
    }

    public String getTitle() {
        return title;
    }
}
