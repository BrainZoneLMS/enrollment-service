# Quy Tắc Nghiệp Vụ Bất Biến — Enrollment & Progress Service

> Tài liệu quy chuẩn hóa toàn bộ các Business Invariants áp dụng trên `enrollment-service`, trích xuất trực tiếp từ `REQ-001` (SRS), `DES-001`, và `ADR-006`.

---

## 1. Single Active Stream Mutex (`BR-STREAM-01` & `ADR-006`)
* **Mục tiêu:** Chống chia sẻ 1 tài khoản học trực tuyến cho nhiều người xem cùng lúc trên nhiều thiết bị.
* **Nguyên tắc kỹ thuật:**
  1. Mỗi học viên (`studentId`) chỉ được duy trì **duy nhất 01 luồng phát video trực tuyến** tại một thời điểm trên toàn hệ sinh thái LMS.
  2. Khi phát video, client gọi `POST /api/v1/enrollments/playback-session` $\rightarrow$ Service tạo khóa Redis:
     - Key: `stream:session:{studentId}`
     - Value: JSON gồm `{ deviceId, clientIp, startedAt, lessonId }`
     - TTL: **15 giây**.
  3. **Nhịp tim Heartbeat:** Trình phát video trên Web/Mobile định kỳ mỗi **10 giây** gửi request heartbeat để gia hạn TTL lên 15 giây.
  4. **Cơ chế chiếm quyền (Stream Takeover):**
     - Nếu học viên mở video trên thiết bị B trong khi thiết bị A đang phát: Thiết bị B ghi đè Redis Key (`SET EX 15s`).
     - Ở lần heartbeat kế tiếp (sau tối đa 10s), thiết bị A gửi heartbeat kèm `deviceId_A` $\neq$ `deviceId_B` trong Redis $\rightarrow$ Service ngắt luồng và trả về **HTTP 409 Conflict** (`STREAM_TAKEN_OVER`).
  5. **Khả năng chịu lỗi (Fail-Open Resilience):**
     - Nếu cụm Redis tạm thời bị gián đoạn, dịch vụ ghi log cảnh báo và **cho phép phát video bình thường (Graceful Degradation)**, tuyệt đối không chặn học viên học tập vì sự cố bộ nhớ đệm.

---

## 2. Ngưỡng Hoàn Thành Bài Học Video $\ge 90\%$ (`BR-PROGRESS-01`)
* **Quy chuẩn tính toán:**
  - Học viên phải có thời lượng xem thực tế tích lũy đạt tối thiểu $\mathbf{\ge 90\%}$ tổng thời lượng bài giảng:
    $$\text{isCompleted} \iff \text{watchedSeconds} \ge (\text{durationSeconds} \times 0.9)$$
  - Tuyệt đối cấm client tự gửi cờ `isCompleted=true`. Máy chủ phải tự tính toán dựa trên `watchedSeconds` và `durationSeconds`.
* **Cơ chế Write-Behind Debounce 60 giây:**
  - Nhịp tim 10 giây lưu mốc xem tạm thời vào Redis Hash `stream:progress:{studentId}:{lessonId}`.
  - Định kỳ mỗi **60 giây** (hoặc khi học viên bấm Pause / Complete / chuyển bài), service mới thực hiện flush đồng bộ xuống bảng PostgreSQL `lesson_progress`.
  - Giảm tới 84% tải ghi I/O cho PostgreSQL.

---

## 3. Điều Kiện Tốt Nghiệp & Bất Biến Giấy Chứng Nhận (`BR-PROGRESS-02..03`)
* **Điều kiện hoàn thành khóa học:**
  $$\text{Course Completed} \iff (100\% \text{ Lesson bắt buộc COMPLETED}) \land (100\% \text{ Quiz bắt buộc PASSED})$$
* **Quy trình 2 giai đoạn (Two-phase Issuance):**
  1. **Phase 1 (Ghi nhận tốt nghiệp):** Cập nhật trạng thái `enrollments.status = 'COMPLETED'`, sinh bản ghi `course_completions`, sinh mã định danh bất biến **Certificate UUID** v4 duy nhất.
  2. **Phase 2 (Sinh PDF & Xuất bản Event):**
     - Trạng thái sinh PDF: `PENDING` $\rightarrow$ `GENERATING` $\rightarrow$ `ISSUED` (hoặc `FAILED`).
     - Tải PDF lên S3/MinIO bucket tĩnh với đường dẫn bất biến `certificates/{certificate_uuid}.pdf`.
     - Xuất bản sự kiện `lms.enrollment.certificate.issued` qua Transactional Outbox.
* **Bảo lưu kết quả vĩnh viễn (Grandfathering Rule):**
  - Khi giảng viên cập nhật đề cương khóa học (thêm bài học/quiz mới) sau ngày học viên tốt nghiệp: Chứng chỉ đã cấp và trạng thái `COMPLETED` của học viên đó **được bảo lưu nguyên vẹn vĩnh viễn**, không bị hạ về `IN_PROGRESS`.

---

## 4. Ghi Danh 1-Click Idempotent & Cổng Gác Tuần Tự (Access Guard)
* **Ghi danh Idempotent (`BR-ENROLL-01`):**
  - Khi học viên bấm nút Ghi danh: Kiểm tra nếu đã có bản ghi `enrollments` thì trả về bản ghi hiện tại với mã `200 OK` (không báo lỗi 500 khi double-click).
* **Cổng gác mở khóa tuần tự (Sequential Lock Guard - `FR-ENROLL-02`):**
  - Nếu khóa học có cờ `is_sequential = true`: Bài học $N+1$ chỉ được mở khóa (`isUnlocked = true`) khi bài học hoặc bài quiz $N$ liền trước đã ở trạng thái `COMPLETED` hoặc `PASSED`.
