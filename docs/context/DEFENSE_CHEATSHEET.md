# Phao Cứu Sinh Bảo Vệ Đồ Án & Phỏng Vấn Tuyển Dụng — Enrollment Service

> Cẩm nang phản xạ nhanh: Tổng hợp 5 câu hỏi "chí mạng" của Giảng viên hội đồng và Nhà tuyển dụng kèm câu trả lời mẫu chuẩn Senior Architect.

---

### Câu 1: "Làm thế nào để hệ thống ngăn chặn việc 1 tài khoản học viên bị chia sẻ cho nhiều người cùng xem video một lúc?"
* **Từ khóa ăn điểm:** `Single Active Stream`, `Redis Mutex Distributed Lock`, `Heartbeat 10s`, `TTL 15s`, `HTTP 409 Conflict`, `Fail-Open`.
* **Câu trả lời mẫu:**
  > *"Dạ thưa thầy/cô, để bảo vệ bản quyền nội dung và ngăn chặn chia sẻ tài khoản học lậu, em thiết kế cơ chế **Single Active Stream Mutex (`ADR-006` / `BR-STREAM-01`)**.  
  > Khi học viên bắt đầu phát video, hệ thống chiếm một khóa phân tán trên Redis `stream:session:{studentId}` với TTL là 15 giây. Trình phát video trên Web/Mobile định kỳ mỗi 10 giây gửi nhịp tim (Heartbeat) để gia hạn khóa.  
  > Nếu học viên mở video trên một thiết bị thứ hai, thiết bị thứ hai sẽ ghi đè khóa Redis này. Ở lần gửi nhịp tim kế tiếp, thiết bị thứ nhất phát hiện `deviceId` của mình không khớp với `deviceId` trong Redis, server sẽ ngắt kết nối và trả về mã phản hồi **HTTP 409 Conflict** (`STREAM_ALREADY_ACTIVE`).  
  > Ngoài ra, để đảm bảo trải nghiệm học viên không bị gián đoạn nếu Redis gặp sự cố, em thiết kế cơ chế **Fail-Open (Graceful Degradation)**: hệ thống ghi log cảnh báo và tạm thời cho phép phát video bình thường."*

---

### Câu 2: "Cứ 10 giây gửi nhịp tim tiến độ 1 lần, nếu có 10.000 học viên thì cơ sở dữ liệu PostgreSQL có bị quá tải không?"
* **Từ khóa ăn điểm:** `Write-Behind Cache`, `Redis Hash Buffer`, `Debounce 60s`, `Atomic GREATEST()`, `Java 21 Virtual Threads`.
* **Câu trả lời mẫu:**
  > *"Dạ, nếu mỗi request 10s đều ghi thẳng xuống PostgreSQL thì DB chắc chắn sẽ bị nghẽn I/O. Do đó em áp dụng mô hình **Write-Behind Debounce Caching**:  
  > Nhịp tim 10s chỉ cập nhật mốc thời gian xem tạm thời vào bộ đệm Redis Hash `stream:progress:{studentId}:{lessonId}` với độ trễ cực thấp (sub-millisecond). Định kỳ mỗi **60 giây** (hoặc khi học viên tạm dừng, chuyển bài), service mới thực hiện flush đồng bộ xuống bảng `lesson_progress` bằng lệnh SQL nguyên tử `GREATEST()`.  
  > Nhờ cơ chế này, hệ thống giảm được hơn **84% tải ghi I/O** xuống cơ sở dữ liệu. Đồng thời kết hợp với **Java 21 Virtual Threads (Loom)**, service có thể tiếp nhận hàng chục nghìn kết nối nhịp tim đồng thời với mức chiếm dụng RAM cực thấp."*

---

### Câu 3: "Khi học viên hoàn thành khóa học, tại sao không gọi trực tiếp API tạo chứng chỉ PDF mà lại dùng Transactional Outbox và RabbitMQ?"
* **Từ khóa ăn điểm:** `Transactional Outbox Pattern`, `Dual-Write Problem`, `Eventual Consistency`, `Non-blocking I/O`.
* **Câu trả lời mẫu:**
  > *"Dạ, việc render file PDF và upload lên MinIO/S3 là một tác vụ I/O nặng và có độ trễ cao (vài giây). Nếu thực hiện đồng bộ ngay trong transaction ghi nhận hoàn thành khóa học, kết nối database sẽ bị giữ quá lâu (HikariCP connection starvation), và nếu tiến trình render PDF bị lỗi thì toàn bộ việc ghi nhận tốt nghiệp của học viên sẽ bị rollback oan.  
  > Để giải quyết, em áp dụng **Transactional Outbox Pattern (`ADR-002`)**: Khi đạt điều kiện tốt nghiệp, service cập nhật `enrollments.status = COMPLETED` và insert sự kiện `lms.enrollment.course.completed` vào bảng `outbox_events` trong **cùng 1 local transaction**. Sau đó, một background worker độc lập sẽ đọc outbox và xuất bản sang RabbitMQ để tiến trình sinh PDF xử lý bất đồng bộ. Điều này đảm bảo tính nhất quán dữ liệu 100%, không bị mất tin nhắn (No Ghost Messages) và không làm nghẽn ứng dụng."*

---

### Câu 4: "Nếu giảng viên bổ sung thêm bài học mới vào khóa học sau khi học viên đã nhận chứng chỉ, kết quả của học viên đó có bị ảnh hưởng không?"
* **Từ khóa ăn điểm:** `Grandfathering Rule`, `Immutable Certificate UUID`, `Bảo lưu kết quả vĩnh viễn`.
* **Câu trả lời mẫu:**
  > *"Dạ không. Theo quy tắc nghiệp vụ `BR-PROGRESS-03`, khi học viên tốt nghiệp, hệ thống đã cấp một mã **Certificate UUID** bất biến duy nhất và lưu trữ bản ghi `course_completions`. Khi Course Service bắn sự kiện `lms.course.course.updated`, Enrollment Service chỉ cập nhật thêm đề cương cho những học viên đang học dở (`status = 'ACTIVE'`). Những học viên đã tốt nghiệp (`COMPLETED`) được bảo lưu kết quả vĩnh viễn, chứng chỉ đã cấp giữ nguyên giá trị pháp lý."*

---

### Câu 5: "Nếu mạng bị lag khiến học viên bấm nút Ghi danh 2 lần liên tiếp (Double Click) thì xử lý thế nào?"
* **Từ khóa ăn điểm:** `Idempotent API`, `Optimistic Locking (@Version)`, `Unique Constraint`.
* **Câu trả lời mẫu:**
  > *"Dạ, endpoint `POST /api/v1/enrollments/courses/{courseId}` được thiết kế theo chuẩn **Idempotent (`BR-ENROLL-01`)**.  
  > Ở tầng CSDL, em đặt ràng buộc khóa duy nhất `UNIQUE(student_id, course_id)`. Khi request thứ 2 gửi đến, service kiểm tra nếu đã tồn tại bản ghi ghi danh hợp lệ thì chỉ việc trả về dữ liệu hiện tại kèm mã **HTTP 200 OK**, không tạo bản ghi trùng lặp và không ném lỗi 500 ra màn hình người dùng."*
