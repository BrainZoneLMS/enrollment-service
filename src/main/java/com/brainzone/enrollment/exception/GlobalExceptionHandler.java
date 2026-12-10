package com.brainzone.enrollment.exception;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import com.lms.common.exception.BaseLmsException;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Bộ xử lý ngoại lệ tập trung toàn dịch vụ Enrollment theo chuẩn RFC 7807 / RFC 9457
 * Kế thừa ResponseEntityExceptionHandler của Spring 6 để tận dụng ProblemDetail gốc.
 */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    /**
     * 1. Xử lý các ngoại lệ nghiệp vụ miền
     */
    @ExceptionHandler(EnrollmentException.class)
    public ProblemDetail handleEnrollmentException(EnrollmentException ex, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(ex.getHttpStatus(), ex.getMessage());
        problem.setType(URI.create("https://api.lms.com/errors/" + ex.getErrorCode().toLowerCase().replace('_', '-')));
        problem.setTitle(ex.getTitle());
        problem.setInstance(URI.create(request.getRequestURI()));

        // Nhúng các trường mở rộng bắt buộc theo ADR-009:
        problem.setProperty("code", ex.getErrorCode());
        problem.setProperty("timestamp", Instant.now().toString());

        return problem;
    }

    /**
     * 2. Xử lý lỗi Bean Validation (@Valid trên Request DTO).
     */
    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(
            MethodArgumentNotValidException ex,
            HttpHeaders headers,
            HttpStatusCode status,
            WebRequest request) {

        ProblemDetail problem = ex.getBody();
        problem.setType(URI.create("https://api.lms.com/errors/invalid-sync-payload"));
        problem.setTitle("Validation Failed");
        problem.setProperty("code", "VALIDATION_FAILED");
        problem.setProperty("timestamp", Instant.now().toString());

        List<Map<String, Object>> invalidParams = ex.getBindingResult()
                .getFieldErrors()
                .stream()
                .map(error -> Map.<String, Object>of(
                        "field", error.getField(),
                        "message", error.getDefaultMessage() != null ? error.getDefaultMessage() : "Invalid value",
                        "rejectedValue", error.getRejectedValue() != null ? String.valueOf(error.getRejectedValue()) : "null"
                ))
                .toList();

        problem.setProperty("invalidParams", invalidParams);

        return createResponseEntity(problem, headers, status, request);
    }

    /**
     * 2b. Xử lý các ngoại lệ dùng chung từ lms-common (401 Unauthorized, 403 Forbidden...).
     */
    @ExceptionHandler(BaseLmsException.class)
    public ProblemDetail handleBaseLmsException(BaseLmsException ex, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(ex.getHttpStatus(), ex.getMessage());
        problem.setType(URI.create("https://api.lms.com/errors/" + ex.getErrorCode().name().toLowerCase().replace('_', '-')));
        problem.setTitle(ex.getErrorCode().getDefaultTitle());
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("code", ex.getErrorCode().name());
        problem.setProperty("timestamp", Instant.now().toString());
        return problem;
    }

    /**
     * 2c. Xử lý xung đột đồng thời (Optimistic Locking / Unique Constraint Race Condition) -> 409 Conflict chuẩn RFC 7807.
     */
    @ExceptionHandler({
            ObjectOptimisticLockingFailureException.class,
            OptimisticLockingFailureException.class,
            DataIntegrityViolationException.class
    })
    public ProblemDetail handleConcurrencyConflictException(Exception ex, HttpServletRequest request) {
        log.warn("Concurrency or data integrity conflict [URI: {}]: {}", request.getRequestURI(), ex.getMessage());

        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.CONFLICT,
                "Yêu cầu bị xung đột dữ liệu do thao tác đồng thời. Vui lòng thử lại."
        );
        problem.setType(URI.create("https://api.lms.com/errors/concurrent-conflict"));
        problem.setTitle("Conflict");
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("code", "CONCURRENT_CONFLICT");
        problem.setProperty("timestamp", Instant.now().toString());
        return problem;
    }

    /**
     * 3. Fallback xử lý mọi ngoại lệ chưa bắt được
     * Tuyệt đối ẩn Stack Trace nội bộ, chỉ ghi log vết trên server.
     */
    @ExceptionHandler(Exception.class)
    public ProblemDetail handleGenericException(Exception ex, HttpServletRequest request) {
        log.error("Unhandled internal server exception [URI: {}]: ", request.getRequestURI(), ex);

        ProblemDetail problem = ProblemDetail.forStatusAndDetail(
                HttpStatus.INTERNAL_SERVER_ERROR,
                "Đã xảy ra lỗi nội bộ không mong muốn. Vui lòng liên hệ quản trị viên."
        );
        problem.setType(URI.create("https://api.lms.com/errors/internal-server-error"));
        problem.setTitle("Internal Server Error");
        problem.setInstance(URI.create(request.getRequestURI()));
        problem.setProperty("code", "INTERNAL_SERVER_ERROR");
        problem.setProperty("timestamp", Instant.now().toString());

        return problem;
    }
}
