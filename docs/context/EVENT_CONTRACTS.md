# Hợp Đồng Sự Kiện RabbitMQ — Enrollment & Progress Service

> Áp dụng theo `ADR-001` (Event Naming & Standard Envelope) và `ADR-002` (Transactional Outbox).

---

## 1. Cấu Trúc Message Envelope Chuẩn (7 Trường Bắt Buộc)

Mọi message do `enrollment-service` xuất bản đều đóng gói theo cấu trúc:

```json
{
  "eventId": "c7a8b9d0-1e2f-3a4b-5c6d-7e8f9a0b1c2d",
  "eventType": "lms.enrollment.course.completed",
  "aggregateType": "ENROLLMENT",
  "aggregateId": "9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d",
  "timestamp": "2026-10-01T08:30:00Z",
  "version": 1,
  "payload": { ... }
}
```

---

## 2. Sự Kiện Xuất Bản (Published Events)

### 2.1. `lms.enrollment.enrollment.created`
* **Exchange:** `lms.events` (Topic)
* **Routing Key:** `lms.enrollment.enrollment.created`
* **Trigger:** Khi học viên ghi danh thành công vào khóa học.
* **Payload:**
```json
{
  "enrollmentId": "9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d",
  "studentId": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
  "courseId": "8fa85f64-5717-4562-b3fc-2c963f66afa7",
  "enrolledAt": "2026-10-01T08:00:00Z"
}
```

### 2.2. `lms.enrollment.course.completed`
* **Routing Key:** `lms.enrollment.course.completed`
* **Trigger:** Khi học viên đạt 100% bài học và 100% quiz bắt buộc.
* **Payload:**
```json
{
  "enrollmentId": "9b1deb4d-3b7d-4bad-9bdd-2b0d7b3dcb6d",
  "studentId": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
  "courseId": "8fa85f64-5717-4562-b3fc-2c963f66afa7",
  "completedAt": "2026-10-01T08:30:00Z",
  "certificateUuid": "550e8400-e29b-41d4-a716-446655440000"
}
```

### 2.3. `lms.enrollment.certificate.issued`
* **Routing Key:** `lms.enrollment.certificate.issued`
* **Trigger:** Khi PDF giấy chứng nhận đã được render và upload xong lên MinIO S3.
* **Payload:**
```json
{
  "certificateUuid": "550e8400-e29b-41d4-a716-446655440000",
  "studentId": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
  "courseId": "8fa85f64-5717-4562-b3fc-2c963f66afa7",
  "pdfUrl": "https://storage.brainzone.io/certificates/550e8400-e29b-41d4-a716-446655440000.pdf",
  "issuedAt": "2026-10-01T08:31:00Z"
}
```

---

## 3. Sự Kiện Tiêu Thụ (Subscribed Events)

### 3.1. `lms.assessment.quiz.passed`
* **Nguồn phát:** `assessment-service`
* **Hành vi xử lý:**
  1. Kiểm tra Idempotency qua bảng `consumed_events` với `eventId`.
  2. Cập nhật `quiz_progress` (`status = 'PASSED'`, `best_score`).
  3. Tính toán lại tổng % hoàn thành của khóa học.
  4. Nếu đạt 100% bài học + 100% quiz $\rightarrow$ kích hoạt quy trình cấp chứng chỉ!

### 3.2. `lms.course.course.updated`
* **Nguồn phát:** `course-service`
* **Hành vi xử lý:** Bổ sung các `lesson_progress` mới cho học viên đang học dở (`status = 'ACTIVE'`). Giữ nguyên chứng chỉ cho học viên đã `COMPLETED`.
