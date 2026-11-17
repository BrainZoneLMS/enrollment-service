# Hợp Đồng Giao Tiếp Liên Dịch Vụ (Inter-Service Contracts) — Enrollment Service

> Quy chuẩn hóa các giao tiếp đồng bộ (OpenFeign) giữa `enrollment-service` với các service đồng hành: `course-service`, `assessment-service`, và `community-service`.

---

## 1. Outbound Calls: Enrollment Service Gọi Ra Ngoài

### 1.1. Gọi Course Service (Lấy đề cương & Link phát video)
* **Client Interface:** `CourseClient`
* **Base URL:** `http://course-service:8082` (hoặc cấu hình qua YAML)
* **Endpoints:**
  1. `GET /internal/courses/{courseId}/curriculum`
     - Mục đích: Lấy danh sách lessonId, quizId và cờ `isSequential` để khởi tạo cây tiến độ khi học viên 1-Click Enroll.
     - Resilience: Fail-Closed (nếu Course Service sập $\rightarrow$ từ chối ghi danh).
  2. `GET /internal/lessons/{lessonId}/streaming-url?studentId={studentId}`
     - Mục đích: Lấy Pre-signed URL MinIO thời hạn động.
     - Resilience: Fail-Closed.

---

## 2. Inbound Calls: Các Service Khác Gọi Vào Enrollment Service

### 2.1. Phục Vụ Assessment Service & Community Service (Access Guard)
* **Endpoint:** `GET /internal/enrollments/check`
* **Query Parameters:**
  - `studentId` (UUID, required)
  - `courseId` (UUID, required)
  - `quizId` (UUID, optional)
* **Hợp đồng Response DTO:**
```java
public record EnrollmentCheckResponse(
    boolean isEnrolled,
    String enrollmentStatus,     // ACTIVE, COMPLETED, EXPIRED
    double progressPercentage,   // 0.0 -> 100.0
    boolean isUnlocked           // true nếu bài quiz/lesson đã mở khóa
) {}
```
* **Kịch bản sử dụng:**
  - **Assessment Service:** Kiểm tra `isEnrolled == true` VÀ `isUnlocked == true` trước khi cho làm Quiz.
  - **Community Service:** Kiểm tra `isEnrolled == true` trước khi cho đặt câu hỏi Q&A (`UC-STU-05`), và `progressPercentage >= 50.0` trước khi cho đánh giá sao (`UC-STU-06`).
