# Danh Mục Mã Lỗi Chuẩn RFC 7807 / RFC 9457 — Enrollment & Progress Service

> Đồng bộ 100% theo DES-SRV-04 §7.3.3 và ADR-009.  
> **Content-Type:** `application/problem+json`

| HTTP Status | Error Code | URI Type | Mô tả chi tiết |
| :--- | :--- | :--- | :--- |
| **`400 Bad Request`** | `COURSE_NOT_PUBLISHED` | `https://api.lms.com/errors/course-not-published` | Khóa học chưa ở trạng thái Published, không thể ghi danh. |
| **`400 Bad Request`** | `INVALID_SYNC_PAYLOAD` | `https://api.lms.com/errors/invalid-sync-payload` | Dữ liệu đồng bộ offline không hợp lệ hoặc vượt quá 50 phần tử. |
| **`403 Forbidden`** | `NOT_ENROLLED` | `https://api.lms.com/errors/not-enrolled` | Học viên chưa ghi danh khóa học và bài học không mở học thử. |
| **`403 Forbidden`** | `LESSON_LOCKED` | `https://api.lms.com/errors/lesson-locked` | Bài học bị khóa do chưa hoàn thành bài trước trong chế độ học tuần tự. |
| **`403 Forbidden`** | `QUIZ_LOCKED` | `https://api.lms.com/errors/quiz-locked` | Bài thi Quiz bị khóa do chưa hoàn thành bài học trước theo tiến trình tuần tự. |
| **`403 Forbidden`** | `FORBIDDEN_OPERATION` | `https://api.lms.com/errors/forbidden` | Cố tình truy cập hoặc chỉnh sửa tiến độ của học viên khác. |
| **`404 Not Found`** | `LESSON_NOT_FOUND` | `https://api.lms.com/errors/lesson-not-found` | Không tìm thấy mã bài học trong đề cương khóa học. |
| **`404 Not Found`** | `CERTIFICATE_NOT_FOUND` | `https://api.lms.com/errors/certificate-not-found` | Mã chứng chỉ UUID tra cứu không tồn tại trên hệ thống. |
| **`409 Conflict`** | `ALREADY_ENROLLED` | `https://api.lms.com/errors/already-enrolled` | Học viên đã có bản ghi ghi danh đang hoạt động. |
| **`409 Conflict`** | `STREAM_TAKEN_OVER` | `https://api.lms.com/errors/concurrent-stream` | Tài khoản đang phát video trên thiết bị khác (BR-STREAM-01). |
| **`422 Unprocessable`** | `COURSE_INCOMPLETE` | `https://api.lms.com/errors/course-incomplete` | Chưa thỏa mãn điều kiện 100% bài giảng/quiz để cấp chứng chỉ. |
| **`503 Unavailable`** | `COURSE_SERVICE_UNAVAILABLE` | `https://api.lms.com/errors/course-service-unavailable` | Lỗi kết nối hoặc timeout khi gọi sang Course Service. |
| **`503 Unavailable`** | `CIRCUIT_BREAKER_OPEN` | `https://api.lms.com/errors/circuit-breaker-open` | Circuit Breaker của Resilience4j đang mở, ngắt kết nối tạm thời. |