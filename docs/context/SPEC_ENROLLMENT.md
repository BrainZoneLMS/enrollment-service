---
id: DES-SRV-04
type: design
title: Đặc tả Thiết kế Chi tiết Enrollment & Progress Service (Service Design Specification)
status: draft
version: 0.3
last_updated: 2026-10-07
relates_to: [DES-001, REQ-001, REF-003, ADR-001, ADR-002, ADR-003, ADR-004, ADR-005, ADR-006, ADR-007, ADR-008, ADR-009, UC-STU-01, UC-STU-02, UC-STU-03, UC-STU-04, UC-STU-05, UC-STU-06, UC-STU-07, UC-STU-09, UC-STU-10, UC-INS-10, UC-ADM-07, DES-SRV-05]
---

# DES-SRV-04 — ĐẶC TẢ THIẾT KẾ CHI TIẾT ENROLLMENT & PROGRESS SERVICE

> **Mục đích:** Tài liệu này đặc tả chi tiết kiến trúc tầng dịch vụ của **Enrollment & Progress Service** (`DES-SRV-04`), chịu trách nhiệm cốt lõi về quản lý ghi danh, lưu trữ và đồng bộ tiến độ học tập đa nền tảng thời gian thực, thực thi cơ chế chống học lậu Single Active Stream qua Redis Mutex, thẩm định điều kiện hoàn thành khóa học và phát hành Giấy chứng nhận tốt nghiệp PDF bất biến. Tài liệu tuân thủ chặt chẽ biểu mẫu chuẩn [REF-003](TEMPLATE_SERVICE_DESIGN.md) và các quyết định kiến trúc từ [ADR-001](../adr/ADR-001.md) đến [ADR-009](../adr/ADR-009.md).

---

## Mục lục (Table of Contents) {#table-of-contents}

* 1. [Tổng quan & Ranh giới Dịch vụ (Service Overview & Boundary)](#section-1-overview)
  * 1.1. [Mục đích Dịch vụ (Purpose)](#overview-purpose)
  * 1.2. [Ranh giới Trách nhiệm (Responsibilities & Boundary)](#overview-boundary)
  * 1.3. [Công nghệ & Ánh xạ Cổng Dịch vụ (Tech Stack & Port Mapping)](#overview-techstack)
* 2. [Bản đồ Use Cases & Luồng Nghiệp vụ (Use Cases Mapping)](#section-2-usecases)
  * 2.1. [Nhóm Use Cases Chủ trì Trực tiếp (Primary Owner — 6 UCs)](#usecases-primary)
  * 2.2. [Nhóm Use Cases Tham gia Phối hợp & Cung cấp Dữ liệu (Collaborator — 5 UCs)](#usecases-collaborator)
* 3. [Thiết kế Cơ sở Dữ liệu Cấp Dịch vụ (Database Design)](#section-3-database)
  * 3.1. [Sơ đồ Thực thể Quan hệ (Mermaid ERD)](#database-erd)
  * 3.2. [Đặc tả Chi tiết Các Bảng Dữ liệu (Schema Tables)](#database-tables)
  * 3.3. [Chiến lược Chỉ mục Tối ưu (Indexing Strategy)](#database-indexes)
* 4. [Quy tắc Nghiệp vụ & Bất biến Miền (Business Invariants)](#section-4-invariants)
  * 4.1. [Danh mục Quy tắc Nghiệp vụ Trọng yếu](#business-rules)
  * 4.2. [Xử lý Tình huống Biên (Edge Cases)](#edge-cases)
* 5. [Hợp đồng RESTful API Chính (API Contracts)](#section-5-api)
  * 5.1. [Danh mục Public REST APIs (`/api/v1/**`)](#api-public-list)
  * 5.2. [Danh mục Internal OpenFeign APIs (`/internal/**`)](#api-internal-list)
  * 5.3. [Đặc tả Chi tiết Từng Endpoint Cốt lõi](#api-endpoint-details)
* 6. [Giao tiếp Liên Dịch vụ & Xử lý Bất đồng bộ (Inter-service Communication)](#section-6-communication)
  * 6.1. [Sự kiện Xuất bản qua RabbitMQ (Published Events)](#events-published)
  * 6.2. [Sự kiện Lắng nghe từ RabbitMQ (Subscribed Events)](#events-subscribed)
  * 6.3. [Lời gọi Đồng bộ OpenFeign Ra Ngoài (Outbound REST Calls)](#openfeign-outbound)
  * 6.4. [Tích hợp Lưu trữ Đối tượng MinIO S3 (Object Storage Integration)](#minio-storage)
  * 6.5. [Đối soát Phân quyền & Phân định Mã lỗi 403 vs 503](#error-code-audit)
* 7. [Bảo mật, Bộ nhớ đệm & Khả năng Phục hồi (NFR & Resilience)](#section-7-nfr)
  * 7.1. [Bảo mật & Phân quyền Truy cập (Security & RBAC)](#security-rbac)
  * 7.2. [Cơ chế Phân tán Redis Single Active Stream Mutex & Bộ đệm Tiến độ](#redis-mutex-details)
  * 7.3. [Khả năng Chịu lỗi & Từ điển Mã lỗi RFC 7807 (Problem Details)](#resilience-errors)
  * 7.4. [Cấu hình Luồng Ảo Java 21 & An Toàn Connection Pool (Virtual Threads & HikariCP per ADR-007)](#virtual-threads-hikaricp)

---

## 1. Tổng quan & Ranh giới Dịch vụ (Service Overview & Boundary) {#section-1-overview}

### 1.1. Mục đích Dịch vụ (Purpose) {#overview-purpose}
**Enrollment & Progress Service** là một trong ba dịch vụ nghiệp vụ cốt lõi (Core Microservices) thuộc hệ sinh thái LMS. Dịch vụ này đóng vai trò là cơ quan kiểm soát quyền truy cập khóa học chính thức (Official Course Access Controller), theo dõi tiến trình tiếp thu bài giảng của học viên (Learning Progress Tracker), và bảo vệ tính công bằng, bản quyền nội dung của nền tảng thông qua việc triệt tiêu hành vi chia sẻ tài khoản học đồng thời.

Dịch vụ đảm bảo trải nghiệm học tập xuyên suốt bằng cách tự động lưu trữ và đồng bộ điểm dừng video thời gian thực giữa Web và Mobile, kích hoạt cơ chế mở khóa bài giảng tuần tự (Sequential Lock), thẩm định điều kiện hoàn thành khóa học, và phát hành Giấy chứng nhận số hóa bất biến (kèm mã `certificate_uuid` và tệp PDF lưu trữ trên MinIO) cho học viên.

### 1.2. Ranh giới Trách nhiệm (Responsibilities & Boundary) {#overview-boundary}

#### Thuộc trách nhiệm của dịch vụ (In-Scope Domain — Single Source of Truth):
* **Quản lý Ghi danh (Enrollment Lifecycle):** Tiếp nhận và ghi nhận học viên đăng ký khóa học (1-Click Enrollment), duy trì trạng thái ghi danh (`ACTIVE`, `COMPLETED`, `CANCELLED`), lưu trữ thuộc tính cấu hình học tập (`is_sequential`) của khóa học để tối ưu hóa việc thẩm định lộ trình.
* **Khởi tạo Khung Tiến độ Đồng bộ:** Khi ghi danh (`UC-STU-01`), dịch vụ nhận cấu trúc đề cương từ Course Service để khởi tạo đồng thời danh sách `lesson_progress` (`NOT_STARTED`) và `quiz_progress` (`passed = false`, `attempt_count = 0`) theo thứ tự hiển thị thống nhất (`sequence_order`) nhằm xác lập mẫu số tính toán % tiến độ toàn diện ($100\%$ video & $100\%$ quiz).
* **Kiểm soát Quyền Phát Video (Streaming Control Plane):** Thẩm định trạng thái ghi danh của học viên trước khi cho phép xem video; quản lý phiên phát độc quyền qua Redis Mutex; áp dụng chính sách Fail-Open có kiểm soát khi Redis gặp sự cố; gọi Course Service để lấy Pre-signed URL từ MinIO với hạn dùng động (Dynamic TTL) theo thời lượng bài giảng.
* **Theo dõi & Đồng bộ Tiến độ Học tập (Progress Tracking & Playback Sync):** Lưu vết chi tiết mốc thời gian đang xem (`last_position_seconds`), thời lượng xem tích lũy thực tế (`watched_seconds`), trạng thái bài học (`NOT_STARTED`, `IN_PROGRESS`, `COMPLETED`), sử dụng Redis Buffering và chiến lược Debounce / Write-Behind 60s để bảo vệ hiệu năng CSDL, và tự động tính toán tỷ lệ phần trăm (%) hoàn thành khóa học thời gian thực.
* **Thực thi Chặn phát Đồng thời (Single Active Stream Enforcement):** Thực thi quy tắc nghiệp vụ `BR-STREAM-01`, duy trì nhịp tim (Heartbeat 10s), phát hiện xung đột và ngắt luồng phát trên thiết bị cũ (`409 Conflict`).
* **Materialized Read-Model Đánh giá:** Tiếp nhận sự kiện `QUIZ_SUBMITTED` từ Assessment Service để lưu trữ điểm số cao nhất (`best_score`) và trạng thái đạt (`passed`) của học viên trong bảng `quiz_progress` nhằm phục vụ tính toán tiến độ mà không cần gọi đồng bộ liên service.
* **Thẩm định & Cấp Chứng chỉ Tốt nghiệp (Certification Engine):** Đối chiếu điều kiện hoàn thành khóa học (`BR-PROGRESS-02`), phát hành mã định danh chứng chỉ bất biến (`certificate_uuid`), khởi tạo bản ghi `certificates` (với `pdf_s3_key = NULL`, `pdf_status = 'PENDING'`). Quy trình sinh tệp PDF được tách biệt thành 2 giai đoạn thông qua RabbitMQ Worker nội bộ (`enrollment.certificate.render.queue`) nhằm bảo đảm tính bền vững (Message Durability) và chống cạn kiệt tài nguyên CPU/I-O; chỉ sau khi Worker upload MinIO thành công, cập nhật `pdf_s3_key` và chuyển `pdf_status = 'READY'`, hệ thống mới xuất bản sự kiện `CERTIFICATE_ISSUED` để Notification Service gửi email (triệt tiêu hoàn toàn race condition gây lỗi 404). Khi học viên hoặc nhà tuyển dụng tải chứng chỉ, dịch vụ sẽ dùng `pdf_s3_key` để sinh Pre-signed URL động tức thời có hạn dùng ngắn, chống nguy cơ chết liên kết do URL hết hạn.
* **Cung cấp Dữ liệu Phân tích & Báo cáo Nội bộ (Internal Metrics):** Phục vụ các chỉ số hoàn thành khóa học cho Giảng viên (`UC-INS-10`) và Quản trị viên nền tảng (`UC-ADM-07`).

#### Không thuộc trách nhiệm của dịch vụ (Out-of-Scope / Hand-off):
* **Không thực hiện xác thực chữ ký JWT hay quản lý phiên đăng nhập:** Trách nhiệm giải mã và thẩm định tính hợp lệ của JWT Token thuộc về **API Gateway** ([ADR-005](../adr/ADR-005.md), [DES-001](../DES-001.md) §5.1). Enrollment & Progress Service là Resource Server nội bộ, chỉ tiếp nhận danh tính và vai trò người dùng đã được Gateway thẩm định qua các HTTP Headers chuẩn hóa (`X-User-Id`, `X-User-Roles`).
* **Không lưu trữ nội dung đề cương hay file video gốc:** Giao phó hoàn toàn cho **Course & Content Service** (`DES-SRV-02`) và hệ thống lưu trữ đối tượng **MinIO S3** (`ADR-007`).
* **Không xử lý khóa Redis Mutex đối với Khách vãng lai:** Khách vãng lai xem bài học Free Preview (`studentId == null` theo `UC-GUEST-02`) được cấp Pre-signed URL trực tiếp có hạn dùng động an toàn và không bị giới hạn bởi Redis Mutex.
* **Không lưu trữ đề thi, câu hỏi hay trực tiếp chấm điểm Quiz:** Giao phó hoàn toàn cho **Assessment Service** (`DES-SRV-05`). Enrollment chỉ nhận kết quả chấm thi cuối cùng qua sự kiện bất đồng bộ RabbitMQ `QUIZ_SUBMITTED`.
* **Không trực tiếp gửi email chúc mừng hay thông báo In-App:** Sau khi cấp chứng chỉ, Enrollment chỉ xuất bản sự kiện `CERTIFICATE_ISSUED`; việc dựng email template và gửi SMTP do **Notification Service** (`DES-SRV-06`) đảm nhiệm.
* **Không quản lý đánh giá sao (Reviews) hay thảo luận bài học (Q&A):** Giao phó cho **Community & Engagement Service** (`DES-SRV-03`).

### 1.3. Công nghệ & Ánh xạ Cổng Dịch vụ (Tech Stack & Port Mapping) {#overview-techstack}
* **Ngôn ngữ & Nền tảng:** Java 21 (LTS) với Project Loom Virtual Threads (`ADR-007`).
* **Framework:** Spring Boot 4.x / Spring Cloud 2025.x (Spring WebMVC, Spring Data JPA, Spring Validation).
* **Cơ sở dữ liệu:** PostgreSQL 16 (`enrollment_db`), kết nối qua HikariCP Connection Pool (Port nội bộ `5432`).
* **Bộ nhớ đệm & Khóa phân tán:** Redis Standalone/Cluster v7.x (Port nội bộ `6379`), sử dụng Spring Data Redis với Lettuce client.
* **Message Broker:** RabbitMQ 3.13+ (Virtual host `/lms`, Topic Exchange `lms.events`, Port nội bộ `5672`).
* **Client Giao tiếp Đồng bộ:** OpenFeign tích hợp Resilience4j (Circuit Breaker, Rate Limiter, Retry).
* **Cổng Container Nội bộ:** `8083` (Ánh xạ qua Docker network `lms-app-net`, không mở port trực tiếp ra host máy chủ - theo `DES-001` §5.2 và `ADR-008`).
* **Phân vùng Mạng Docker:** Tham gia đồng thời 2 mạng nội bộ:
  * `lms-app-net`: Tiếp nhận định tuyến từ API Gateway, gọi đồng bộ OpenFeign tới Course Service, kết nối Redis và RabbitMQ.
  * `lms-data-net`: Mạng cách ly Zero-Trust kết nối trực tiếp JDBC tới CSDL PostgreSQL `postgres_enroll` (:5432).
* **Giám sát & Đo lường:** Spring Boot Actuator (`GET /actuator/health`, `GET /actuator/prometheus` theo `ADR-004`).

---

## 2. Bản đồ Use Cases & Luồng Nghiệp vụ (Use Cases Mapping) {#section-2-usecases}

Theo bảng phân công trách nhiệm tại [DES-001 §8.3 (Service Inventory Traceability Matrix)](../DES-001.md#L1671) và tài liệu yêu cầu [02_SRS.md](../../requirements/02_SRS.md), **Enrollment & Progress Service** chịu trách nhiệm chính (**Primary Owner**) đối với **6 Use Cases** cốt lõi của Học viên, đồng thời giữ vai trò "Cổng gác thẩm định quyền truy cập & cung cấp số liệu" (**Collaborator / Access Guard Provider**) cho **5 Use Cases** liên dịch vụ:

### 2.1. Nhóm Use Cases Chủ trì Trực tiếp (Primary Owner — 6 UCs) {#usecases-primary}

| Mã Use Case | Tên Use Case | Vai trò Thực hiện | Độ Phức tạp | Trọng tâm Xử lý Kỹ thuật |
| :--- | :--- | :--- | :---: | :--- |
| **`UC-STU-01`** | **Ghi danh tham gia khóa học** | Student | Trung bình | • 1-Click Enrollment cho học viên đã đăng nhập (Idempotent 200 OK khi double-click).<br>• Gọi OpenFeign sang Course Service lấy đề cương cấu trúc bài học/quiz và cờ chế độ học `is_sequential` **bên ngoài** Database Transaction (tránh giữ connection pool HikariCP).<br>• Mở `@Transactional` batch insert bản ghi `enrollments` ($0\%$, lưu `is_sequential`), danh sách `lesson_progress` và `quiz_progress` (`attempt_count = 0`) đồng nhất theo `sequence_order`.<br>• Ghi Outbox sự kiện `ENROLLMENT_CREATED`. |
| **`UC-STU-02`** | **Học bài giảng & Xem tài liệu** | Student | Cao | • Control Plane phân quyền: Cho phép Anonymous/Khách xem thử nếu là Free Preview (`UC-GUEST-02`); bắt buộc ghi danh đối với bài học thường.<br>• Với Khách vãng lai xem Free Preview: Cấp Dynamic Pre-signed URL trực tiếp, bỏ qua Redis Mutex.<br>• Với Học viên đã đăng nhập: Chiếm khóa Redis Mutex phiên phát (`stream:session:{studentId}`); áp dụng Fail-Open graceful degradation nếu Redis gián đoạn.<br>• Gọi OpenFeign sang Course Service lấy Pre-signed URL MinIO với Dynamic TTL: $\max(900, \text{durationSeconds} + 1800)$.<br>• Trả về `playbackUrl`, `videoSourceType` và mốc dừng cuối cùng `lastStopPosition`. |
| **`UC-STU-03`** | **Đồng bộ tiến độ xem đa nền tảng** | Student | Cao | • Tiếp nhận Heartbeat định kỳ 10s từ Web/Mobile Player.<br>• Đối soát `deviceId` với phiên lưu trong Redis Mutex (`BR-STREAM-01`).<br>• Nếu phát hiện bị chiếm quyền bởi thiết bị khác $\rightarrow$ Trả về mã lỗi `409 Conflict (STREAM_TAKEN_OVER)`.<br>• Nếu hợp lệ $\rightarrow$ Gia hạn TTL Redis 30s và đệm vị trí xem trên Redis Hash `stream:progress:{studentId}:{lessonId}`; thực thi chiến lược Write-Behind / Debounce định kỳ mỗi 60s (hoặc khi pause/complete) flush xuống PostgreSQL `lesson_progress` bằng lệnh SQL nguyên tử `GREATEST()`, giảm 84% tải ghi I/O.<br>• Hỗ trợ endpoint batch sync tiến độ khi thiết bị vừa kết nối lại mạng. |
| **`UC-STU-04`** | **Học theo mở khóa tuần tự** | Student | Trung bình | • Kiểm tra điều kiện mở khóa (Sequential Lock theo `FR-ENROLL-02`) dựa trên cờ `enrollments.is_sequential` và thứ tự đồng nhất `sequence_order` giữa bài giảng và quiz trong từng chương.<br>• Nếu `is_sequential = false` $\rightarrow$ Mở toàn bộ bài học (Flexible Mode).<br>• Nếu `is_sequential = true` $\rightarrow$ Đánh dấu bài học `COMPLETED` khi xem $\ge 90\%$ (`BR-PROGRESS-01`), mở khóa bài học/quiz kế tiếp trong danh mục đề cương.<br>• Tính toán lại tỷ lệ hoàn thành khóa học. |
| **`UC-STU-09`** | **Xem Dashboard học tập cá nhân** | Student | Thấp | • Truy vấn danh sách khóa học học viên đã ghi danh kèm % tiến độ hiện tại.<br>• Trích xuất bài học đang học dang dở gần nhất (nhờ chỉ mục `idx_lesson_progress_resume`) để hiển thị nút "Học tiếp".<br>• Liệt kê danh sách chứng chỉ đã đạt được kèm liên kết xem/tải. |
| **`UC-STU-10`** | **Nhận & Tải Giấy chứng nhận** | Student | Cao | • Tự động kích hoạt khi tiến độ khóa học đạt 100% (toàn bộ video $\ge 90\%$, toàn bộ quiz đã pass theo `BR-PROGRESS-02`).<br>• Cấp mã định danh bất biến `certificate_uuid` và lưu vào `certificates` (`BR-PROGRESS-03`).<br>• Xuất bản sự kiện `COURSE_COMPLETED`, kích hoạt Worker nội bộ qua RabbitMQ queue `enrollment.certificate.render.queue` để render PDF và upload MinIO S3.<br>• Sau khi tệp PDF sẵn sàng trên MinIO, phát hành sự kiện `CERTIFICATE_ISSUED` cho Notification Service.<br>• Cung cấp API tải/tra cứu chứng chỉ công khai theo UUID. |

### 2.2. Nhóm Use Cases Tham gia Phối hợp & Cung cấp Dữ liệu Thẩm định (Collaborator / Access Guard Provider — 5 UCs) {#usecases-collaborator}

| Mã Use Case | Tên Use Case | Primary Service | Vai trò Actor | Độ Phức tạp | Trọng tâm Phối hợp Kỹ thuật của Enrollment Service |
| :--- | :--- | :--- | :--- | :---: | :--- |
| **`UC-STU-05`** | **Hỏi đáp & Thảo luận dưới bài học** | Community Service | Student | Thấp | **Cổng gác Thẩm định Ghi danh:** Phục vụ Community Service gọi OpenFeign sang `GET /internal/enrollments/check?studentId=...&courseId=...` để kiểm tra học viên đã ghi danh hợp lệ (`isEnrolled = true`) trước khi cho phép tạo bài thảo luận Q&A theo `BR-COMM-01`. |
| **`UC-STU-06`** | **Đánh giá & Nhận xét khóa học** | Community Service | Student | Thấp | **Cổng gác Thẩm định Điều kiện Review:** Phục vụ Community Service gọi OpenFeign sang `GET /internal/enrollments/check?studentId=...&courseId=...` để kiểm tra học viên đã ghi danh VÀ có tỷ lệ tiến độ $\ge 50\%$ (`progressPercent >= 50.0`) theo quy định `BR-COMM-02` trước khi cho phép đánh giá sao. |
| **`UC-STU-07`** | **Làm bài kiểm tra trắc nghiệm (Quiz)** | Assessment Service | Student | Trung bình | **Cổng gác Thẩm định Quyền thi & Sequential Lock:** Phục vụ Assessment Service gọi OpenFeign sang `GET /internal/enrollments/check?studentId=...&courseId=...&quizId=...` để xác thực học viên đã ghi danh VÀ bài học/quiz tuần tự liền trước đã hoàn thành (`isUnlocked = true` theo `FR-ENROLL-02`) trước khi cấp phát đề thi. |
| **`UC-INS-10`** | **Xem Dashboard thống kê & Báo cáo** | Instructor Portal / Gateway | Instructor | Trung bình | **Nhà cung cấp Dữ liệu Tiến độ Giảng viên:** Cung cấp Internal OpenFeign Endpoint `GET /internal/enrollments/metrics/course/{courseId}` tổng hợp số lượng học viên ghi danh, tỷ lệ hoàn thành và phổ tiến độ theo từng khóa học (tối ưu hóa qua chỉ mục `idx_enrollments_course_status`). |
| **`UC-ADM-07`** | **Xem Dashboard báo cáo toàn sàn** | Admin Portal / Gateway | Admin | Trung bình | **Nhà cung cấp Dữ liệu Phân tích Toàn sàn:** Cung cấp Internal OpenFeign Endpoint `GET /internal/enrollments/metrics/platform` tính toán tổng lượt ghi danh toàn hệ thống và tỷ lệ hoàn thành trung bình toàn sàn (Platform Completion Rate). |

---

## 3. Thiết kế Cơ sở Dữ liệu Cấp Dịch vụ (Database Design) {#section-3-database}

Cơ sở dữ liệu độc lập của dịch vụ là **`enrollment_db`** (PostgreSQL 16), tuân thủ triệt để nguyên tắc *Database-per-service*. Tuyệt đối không tạo Foreign Key vật lý sang các CSDL khác (`course_db`, `auth_db`, `assessment_db`).

### 3.1. Sơ đồ Thực thể Quan hệ (Mermaid ERD) {#database-erd}

```mermaid
erDiagram
    ENROLLMENTS ||--o{ LESSON_PROGRESS : "tracks"
    ENROLLMENTS ||--o{ QUIZ_PROGRESS : "materializes"
    ENROLLMENTS ||--o| COURSE_COMPLETIONS : "achieves"
    ENROLLMENTS ||--o| CERTIFICATES : "issues"

    ENROLLMENTS {
        uuid id PK
        uuid student_id "Indexed"
        uuid course_id "Indexed"
        varchar status "ACTIVE, COMPLETED, CANCELLED (CHECK)"
        numeric progress_percent "0.00 to 100.00 (CHECK)"
        boolean is_sequential "Chế độ học tuần tự (UC-STU-04)"
        integer version "Optimistic Locking (@Version)"
        timestamptz last_accessed_at "Mốc học gần nhất"
        timestamptz completed_at
        timestamptz created_at
        timestamptz updated_at
    }

    LESSON_PROGRESS {
        uuid id PK
        uuid enrollment_id FK "Indexed, ON DELETE CASCADE"
        uuid student_id "Indexed"
        uuid course_id "Indexed"
        uuid chapter_id
        uuid lesson_id "Indexed"
        integer lesson_order "Thứ tự bài học trong đề cương"
        varchar lesson_type "VIDEO, READING (CHECK)"
        varchar status "NOT_STARTED, IN_PROGRESS, COMPLETED (CHECK)"
        integer last_position_seconds "Vị trí dừng xem (CHECK >= 0)"
        integer watched_seconds "Thời lượng xem tích lũy thực tế (CHECK >= 0)"
        integer duration_seconds "Tổng thời lượng video (CHECK >= 0)"
        timestamptz completed_at
        timestamptz created_at
        timestamptz updated_at
    }

    QUIZ_PROGRESS {
        uuid id PK
        uuid enrollment_id FK "Indexed, ON DELETE CASCADE"
        uuid student_id "Indexed"
        uuid course_id "Indexed"
        uuid chapter_id "Mã chương mục (Sequential Lock)"
        uuid quiz_id "Indexed"
        integer item_order "Thứ tự tuần tự trong đề cương"
        numeric best_score "Điểm cao nhất (CHECK >= 0.00)"
        boolean passed "Trạng thái đạt"
        integer attempt_count "Mặc định 0 khi vừa ghi danh (CHECK >= 0)"
        uuid last_attempt_id
        timestamptz completed_at
        timestamptz created_at
        timestamptz updated_at
    }

    COURSE_COMPLETIONS {
        uuid id PK
        uuid enrollment_id FK "Unique, ON DELETE RESTRICT (Audit Snapshot)"
        uuid student_id "Indexed"
        uuid course_id "Indexed"
        timestamptz completed_at
        integer total_lessons_completed
        integer total_quizzes_passed
        timestamptz created_at
    }

    CERTIFICATES {
        uuid id PK
        uuid certificate_uuid UK "Mã chứng chỉ công khai bất biến"
        uuid enrollment_id FK "Unique, ON DELETE RESTRICT"
        uuid student_id "Indexed"
        uuid course_id "Indexed"
        varchar student_name "Tên học viên tại thời điểm cấp"
        varchar course_title "Tên khóa học tại thời điểm cấp"
        timestamptz issued_at "Thời điểm cấp bất biến"
        varchar pdf_s3_key "MinIO S3 object key tĩnh bất biến"
        varchar pdf_status "PENDING, PROCESSING, READY, FAILED (CHECK)"
        varchar status "ACTIVE, REVOKED (CHECK)"
        timestamptz created_at
        timestamptz updated_at
    }

    OUTBOX_EVENTS {
        uuid id PK
        varchar aggregate_type
        uuid aggregate_id
        varchar event_type
        jsonb payload "Message Envelope chuẩn 7 trường"
        varchar status "PENDING, PROCESSING, SENT, FAILED (CHECK)"
        integer retry_count "Số lần thử lại chống Poison Message"
        text last_error "Chi tiết lỗi gửi gần nhất"
        timestamptz created_at
        timestamptz processed_at
    }

    CONSUMED_EVENTS {
        uuid event_id PK
        varchar event_type
        varchar producer
        timestamptz consumed_at
    }
```

### 3.2. Đặc tả Chi tiết Các Bảng Dữ liệu (Schema Tables) {#database-tables}

#### 3.2.1. Bảng `enrollments`
* **Mô tả:** Quản lý vòng đời và trạng thái ghi danh của học viên vào khóa học.
* **Ràng buộc:** Cặp `(student_id, course_id)` là duy nhất (`UNIQUE`). Ràng buộc toàn vẹn miền giá trị `CHECK (progress_percent >= 0.00 AND progress_percent <= 100.00)` và `CHECK (status IN ('ACTIVE', 'COMPLETED', 'CANCELLED'))`.
* **Cơ chế Khóa Lạc quan (Optimistic Locking):** Trường `version` phục vụ cơ chế `@Version` ngăn ngừa lỗi Lost Update khi có nhiều luồng cập nhật tiến độ đồng thời (ví dụ: REST API nộp bài đọc và RabbitMQ Consumer tiếp nhận kết quả thi Quiz gần như cùng lúc).

| Tên Cột | Kiểu Dữ liệu | Nullable | Khóa | Mặc định | Ý nghĩa & Ràng buộc nghiệp vụ |
| :--- | :--- | :---: | :---: | :--- | :--- |
| `id` | `UUID` | No | PK | `gen_random_uuid()` | Khóa chính định danh lượt ghi danh |
| `student_id` | `UUID` | No | — | — | Mã học viên (Logic FK sang `auth_db.users`) |
| `course_id` | `UUID` | No | — | — | Mã khóa học (Logic FK sang `course_db.courses`) |
| `status` | `VARCHAR(20)` | No | — | `'ACTIVE'` | Trạng thái: `ACTIVE`, `COMPLETED`, `CANCELLED` (`CHECK`) |
| `progress_percent`| `NUMERIC(5,2)`| No | — | `0.00` | Tiến độ tổng thể từ `0.00` đến `100.00` (`CHECK`) |
| `is_sequential` | `BOOLEAN` | No | — | `false` | Chế độ học tuần tự (`UC-STU-04`, `FR-ENROLL-02`; true = Sequential, false = Flexible) |
| `version` | `INTEGER` | No | — | `0` | Phiên bản khóa lạc quan (Optimistic Locking `@Version`) |
| `last_accessed_at`| `TIMESTAMPTZ` | Yes | — | `NULL` | Mốc thời gian học viên truy cập học gần nhất |
| `completed_at` | `TIMESTAMPTZ` | Yes | — | `NULL` | Thời điểm hoàn thành toàn bộ khóa học |
| `created_at` | `TIMESTAMPTZ` | No | — | `CURRENT_TIMESTAMP` | Thời điểm ghi danh khóa học |
| `updated_at` | `TIMESTAMPTZ` | No | — | `CURRENT_TIMESTAMP` | Thời điểm cập nhật trạng thái tiến độ |

#### 3.2.2. Bảng `lesson_progress`
* **Mô tả:** Ghi nhận chi tiết tiến độ học tập từng bài học (Video hoặc Reading) của học viên.
* **Ràng buộc:** Cặp `(enrollment_id, lesson_id)` là duy nhất (`UNIQUE`). Khóa ngoại `FOREIGN KEY (enrollment_id) REFERENCES enrollments(id) ON DELETE CASCADE`.
* **Ràng buộc Miền Giá Trị:** `CHECK (status IN ('NOT_STARTED', 'IN_PROGRESS', 'COMPLETED'))`, `CHECK (lesson_type IN ('VIDEO', 'READING'))`, `CHECK (last_position_seconds >= 0 AND watched_seconds >= 0 AND duration_seconds >= 0)`.

| Tên Cột | Kiểu Dữ liệu | Nullable | Khóa | Mặc định | Ý nghĩa & Ràng buộc nghiệp vụ |
| :--- | :--- | :---: | :---: | :--- | :--- |
| `id` | `UUID` | No | PK | `gen_random_uuid()` | Khóa chính định danh bản ghi tiến độ |
| `enrollment_id` | `UUID` | No | FK | — | Khóa ngoại tham chiếu bảng `enrollments.id` (Cascade) |
| `student_id` | `UUID` | No | — | — | Mã học viên (denormalize để query nhanh) |
| `course_id` | `UUID` | No | — | — | Mã khóa học (denormalize) |
| `chapter_id` | `UUID` | No | — | — | Mã chương mục chứa bài học này |
| `lesson_id` | `UUID` | No | — | — | Mã bài học (Logic FK sang `course_db.lessons`) |
| `lesson_order` | `INTEGER` | No | — | `0` | Thứ tự toàn cục của bài học trong chương/đề cương (`sequence_order` để đối soát tuần tự `UC-STU-04`) |
| `lesson_type` | `VARCHAR(20)` | No | — | `'VIDEO'` | Loại bài học: `VIDEO`, `READING` (`CHECK`) |
| `status` | `VARCHAR(20)` | No | — | `'NOT_STARTED'` | Trạng thái: `NOT_STARTED`, `IN_PROGRESS`, `COMPLETED` (`CHECK`) |
| `last_position_seconds`| `INTEGER` | No | — | `0` | Vị trí dừng phát gần nhất (tính bằng giây, `CHECK >= 0`) |
| `watched_seconds`| `INTEGER` | No | — | `0` | Tổng thời lượng xem thực tế tích lũy (chống tua video gian lận, `CHECK >= 0`) |
| `duration_seconds` | `INTEGER` | No | — | `0` | Tổng thời lượng bài giảng video (tính bằng giây, `CHECK >= 0`) |
| `completed_at` | `TIMESTAMPTZ` | Yes | — | `NULL` | Mốc thời gian hoàn thành bài học ($\ge 90\%$) |
| `created_at` | `TIMESTAMPTZ` | No | — | `CURRENT_TIMESTAMP` | Thời điểm khởi tạo |
| `updated_at` | `TIMESTAMPTZ` | No | — | `CURRENT_TIMESTAMP` | Thời điểm cập nhật heartbeat/tiến độ cuối |

#### 3.2.3. Bảng `quiz_progress` (Materialized Read-Model)
* **Mô tả:** Lưu trữ kết quả thi kiểm tra trắc nghiệm của học viên nhận qua sự kiện RabbitMQ `QUIZ_SUBMITTED`, đóng vai trò là read-model cục bộ phục vụ việc tính toán tiến độ khóa học mà không cần gọi sync sang Assessment Service (`ADR-002`). Bảng được khởi tạo đồng thời cùng `lesson_progress` lúc ghi danh (`UC-STU-01`) từ danh sách Quiz trong đề cương để xác lập mẫu số đầy đủ cho việc tính toán tiến độ và định vị thứ tự tuần tự trong toàn khóa học.
* **Ràng buộc:** Cặp `(enrollment_id, quiz_id)` là duy nhất (`UNIQUE`). Khóa ngoại `FOREIGN KEY (enrollment_id) REFERENCES enrollments(id) ON DELETE CASCADE`.
* **Ràng buộc Miền Giá Trị:** `CHECK (best_score >= 0.00)`, `CHECK (attempt_count >= 0)`.

| Tên Cột | Kiểu Dữ liệu | Nullable | Khóa | Mặc định | Ý nghĩa & Ràng buộc nghiệp vụ |
| :--- | :--- | :---: | :---: | :--- | :--- |
| `id` | `UUID` | No | PK | `gen_random_uuid()` | Khóa chính bản ghi tiến độ bài thi |
| `enrollment_id` | `UUID` | No | FK | — | Khóa ngoại tham chiếu bảng `enrollments.id` (Cascade) |
| `student_id` | `UUID` | No | — | — | Mã học viên |
| `course_id` | `UUID` | No | — | — | Mã khóa học |
| `chapter_id` | `UUID` | No | — | — | Mã chương mục chứa bài quiz (phục vụ Sequential Lock) |
| `quiz_id` | `UUID` | No | — | — | Mã bài thi Quiz (Logic FK sang `assessment_db.quizzes`) |
| `item_order` | `INTEGER` | No | — | `0` | Thứ tự toàn cục của bài quiz trong chương/đề cương (`sequence_order` để đối soát tuần tự với các bài học) |
| `best_score` | `NUMERIC(5,2)`| No | — | `0.00` | Điểm số cao nhất học viên đạt được qua các lượt làm (`CHECK >= 0.00`) |
| `passed` | `BOOLEAN` | No | — | `false` | Đã đạt bài thi theo Passing Score (`BR-QUIZ-02`) |
| `attempt_count` | `INTEGER` | No | — | `0` | Số lần học viên đã nộp bài (`0` khi vừa ghi danh, `CHECK >= 0`) |
| `last_attempt_id`| `UUID` | Yes | — | `NULL` | ID lượt thi gần nhất do Assessment Service phát hành |
| `completed_at` | `TIMESTAMPTZ` | Yes | — | `NULL` | Thời điểm đầu tiên bài thi đạt trạng thái `passed = true` |
| `created_at` | `TIMESTAMPTZ` | No | — | `CURRENT_TIMESTAMP` | Thời điểm ghi nhận bản ghi lúc ghi danh |
| `updated_at` | `TIMESTAMPTZ` | No | — | `CURRENT_TIMESTAMP` | Thời điểm cập nhật kết quả mới nhất |

#### 3.2.4. Bảng `course_completions`
* **Mô tả:** Bản ghi xác nhận sự kiện hoàn thành khóa học chính thức, đóng vai trò là **Audit Snapshot bất biến** và **Analytics Read Model** phục vụ đối soát dữ liệu và trích xuất báo cáo nhanh (`UC-INS-10`, `UC-ADM-07`) mà không cần tổng hợp lại từ các bảng con.
* **Ràng buộc:** `enrollment_id` là duy nhất (`UNIQUE`). Khóa ngoại `FOREIGN KEY (enrollment_id) REFERENCES enrollments(id) ON DELETE RESTRICT` nhằm ngăn chặn vô tình xóa bản ghi hoàn thành lịch sử.

| Tên Cột | Kiểu Dữ liệu | Nullable | Khóa | Mặc định | Ý nghĩa & Ràng buộc nghiệp vụ |
| :--- | :--- | :---: | :---: | :--- | :--- |
| `id` | `UUID` | No | PK | `gen_random_uuid()` | Khóa chính định danh hoàn thành khóa học |
| `enrollment_id` | `UUID` | No | FK | — | Khóa ngoại tham chiếu duy nhất bảng `enrollments.id` (RESTRICT) |
| `student_id` | `UUID` | No | — | — | Mã học viên hoàn thành |
| `course_id` | `UUID` | No | — | — | Mã khóa học hoàn thành |
| `completed_at` | `TIMESTAMPTZ` | No | — | `CURRENT_TIMESTAMP` | Mốc thời gian hoàn thành chính thức |
| `total_lessons_completed`| `INTEGER` | No | — | — | Số lượng bài học hoàn thành tại thời điểm cấp |
| `total_quizzes_passed` | `INTEGER` | No | — | — | Số lượng bài quiz đã vượt qua |
| `created_at` | `TIMESTAMPTZ` | No | — | `CURRENT_TIMESTAMP` | Thời điểm ghi nhận vào hệ thống |

#### 3.2.5. Bảng `certificates`
* **Mô tả:** Lưu thông tin Giấy chứng nhận hoàn thành khóa học. Bản ghi này có tính chất **Bất biến tuyệt đối (Immutable)** theo quy tắc `BR-PROGRESS-03` và `ADR-002`.
* **Lưu ý Kiến trúc về Tệp PDF:** CSDL **chỉ lưu trữ MinIO S3 Object Key tĩnh** (`pdf_s3_key`) và trạng thái kết xuất (`pdf_status`), **tuyệt đối không lưu Pre-signed URL có chữ ký bảo mật** vào CSDL vì Pre-signed URL luôn có thời hạn hết hạn (TTL) và độ dài lớn (dễ gây lỗi tràn bộ đệm và lỗi 403 sau một thời gian). Khi người dùng yêu cầu tải chứng chỉ, dịch vụ sẽ sử dụng `pdf_s3_key` để sinh Pre-signed URL động tức thời với hạn dùng ngắn.
* **Ràng buộc:** `certificate_uuid` là duy nhất (`UNIQUE`), `enrollment_id` là duy nhất (`UNIQUE`). Khóa ngoại `ON DELETE RESTRICT`. Ràng buộc `CHECK (pdf_status IN ('PENDING', 'PROCESSING', 'READY', 'FAILED'))` và `CHECK (status IN ('ACTIVE', 'REVOKED'))`.

| Tên Cột | Kiểu Dữ liệu | Nullable | Khóa | Mặc định | Ý nghĩa & Ràng buộc nghiệp vụ |
| :--- | :--- | :---: | :---: | :--- | :--- |
| `id` | `UUID` | No | PK | `gen_random_uuid()` | Khóa chính nội bộ CSDL |
| `certificate_uuid`| `UUID` | No | UK | `gen_random_uuid()` | Mã công khai tra cứu chứng chỉ (bất biến) |
| `enrollment_id` | `UUID` | No | FK | — | Khóa ngoại liên kết duy nhất `enrollments.id` (RESTRICT) |
| `student_id` | `UUID` | No | — | — | Mã học viên được cấp chứng chỉ |
| `course_id` | `UUID` | No | — | — | Mã khóa học cấp chứng chỉ |
| `student_name` | `VARCHAR(255)`| No | — | — | Họ tên học viên tại thời điểm cấp chứng chỉ |
| `course_title` | `VARCHAR(255)`| No | — | — | Tên khóa học tại thời điểm cấp chứng chỉ |
| `issued_at` | `TIMESTAMPTZ` | No | — | `CURRENT_TIMESTAMP` | Thời điểm phát hành chứng chỉ bất biến |
| `pdf_s3_key` | `VARCHAR(255)`| Yes | — | `NULL` | Object Key tĩnh trên MinIO S3 (ví dụ: `certificates/550e8400...pdf`) |
| `pdf_status` | `VARCHAR(20)` | No | — | `'PENDING'` | Trạng thái sinh PDF: `PENDING`, `PROCESSING`, `READY`, `FAILED` (`CHECK`) |
| `status` | `VARCHAR(20)` | No | — | `'ACTIVE'` | Trạng thái: `ACTIVE`, `REVOKED` (Chỉ bị thu hồi bởi Admin khi có gian lận) |
| `created_at` | `TIMESTAMPTZ` | No | — | `CURRENT_TIMESTAMP` | Thời điểm lưu bản ghi |
| `updated_at` | `TIMESTAMPTZ` | No | — | `CURRENT_TIMESTAMP` | Thời điểm cập nhật |

#### 3.2.6. Bảng hạ tầng `outbox_events` (Transactional Outbox Pattern)
* **Mô tả:** Hiện thực Transactional Outbox Pattern ([ADR-002](../adr/ADR-002.md)) phục vụ xuất bản các sự kiện domain (`ENROLLMENT_CREATED`, `COURSE_COMPLETED`, `CERTIFICATE_ISSUED`) lên RabbitMQ một cách tin cậy, đảm bảo tính nhất quán dữ liệu nguyên tử giữa CSDL và Message Broker mà không gây mất mát dữ liệu.
* **Cơ chế:** Lưu trữ trọn vẹn Message Envelope chuẩn 7 trường theo [ADR-001](../adr/ADR-001.md) trong cột `payload`. Outbox Poller chỉ việc SELECT và publish trực tiếp chuỗi JSON này lên RabbitMQ Exchange `lms.events`.
* **Ràng buộc:** Khóa chính `id UUID`. Ràng buộc `CHECK (status IN ('PENDING', 'PROCESSING', 'SENT', 'FAILED'))` và `CHECK (retry_count >= 0)`.

| Tên Cột | Kiểu Dữ liệu PostgreSQL | Nullable | Khóa | Mặc định | Ý nghĩa & Ràng buộc nghiệp vụ |
| :--- | :--- | :---: | :---: | :--- | :--- |
| `id` | `UUID` | No | PK | `gen_random_uuid()` | Khóa chính định danh duy nhất của bản ghi outbox |
| `aggregate_type` | `VARCHAR(50)` | No | — | — | Loại aggregate phát sinh sự kiện (`ENROLLMENT`, `CERTIFICATE`) |
| `aggregate_id` | `UUID` | No | — | — | Mã định danh aggregate tương ứng (`enrollment_id`, `certificate_id`) |
| `event_type` | `VARCHAR(100)` | No | — | — | Tên sự kiện domain (`ENROLLMENT_CREATED`, `COURSE_COMPLETED`, `CERTIFICATE_ISSUED`) |
| `payload` | `JSONB` | No | — | — | Chứa trọn vẹn Message Envelope chuẩn 7 trường theo [ADR-001](../adr/ADR-001.md) |
| `status` | `VARCHAR(20)` | No | — | `'PENDING'` | Trạng thái xử lý: `PENDING`, `PROCESSING`, `SENT`, `FAILED` (`CHECK`) |
| `retry_count` | `INTEGER` | No | — | `0` | Số lần thử lại xuất bản RabbitMQ, chống treo do Poison Message (`CHECK >= 0`) |
| `last_error` | `TEXT` | Yes | — | `NULL` | Ghi nhận chi tiết ngoại lệ kỹ thuật khi xuất bản RabbitMQ thất bại |
| `created_at` | `TIMESTAMPTZ` | No | — | `CURRENT_TIMESTAMP` | Thời điểm ghi bản ghi outbox cùng transaction nghiệp vụ |
| `processed_at` | `TIMESTAMPTZ` | Yes | — | `NULL` | Thời điểm Outbox Poller phát hành message lên RabbitMQ thành công |

#### 3.2.7. Bảng hạ tầng `consumed_events` (Idempotent Consumer Pattern)
* **Mô tả:** Hiện thực Idempotent Consumer Pattern ([ADR-001](../adr/ADR-001.md)) nhằm triệt tiêu nguy cơ xử lý trùng lặp khi RabbitMQ phân phối lại message (At-Least-Once Delivery).
* **Ràng buộc:** Khóa chính `event_id` là mã UUID duy nhất của message nhận từ Producer.

| Tên Cột | Kiểu Dữ liệu PostgreSQL | Nullable | Khóa | Mặc định | Ý nghĩa & Ràng buộc nghiệp vụ |
| :--- | :--- | :---: | :---: | :--- | :--- |
| `event_id` | `UUID` | No | PK | — | Mã UUID của message từ Producer (chống xử lý trùng lặp - Idempotency) |
| `event_type` | `VARCHAR(100)` | No | — | — | Tên sự kiện domain đã tiêu thụ (`COURSE_UPDATED`, `QUIZ_SUBMITTED`) |
| `producer` | `VARCHAR(50)` | No | — | — | Service phát hành message (`course-service`, `assessment-service`) |
| `consumed_at` | `TIMESTAMPTZ` | No | — | `CURRENT_TIMESTAMP` | Mốc thời gian hoàn tất xử lý và lưu vết idempotency |

### 3.3. Chiến lược Chỉ mục Tối ưu (Indexing Strategy) {#database-indexes}
Để đáp ứng các tiêu chuẩn khắt khe về hiệu năng (`NFR-PERF-01` $\le 300\text{ms}$, truy vấn tiến độ $< 50\text{ms}$), các chỉ mục sau được thiết lập:

* `idx_enrollments_student_course`: Unique Index trên `enrollments(student_id, course_id)` phục vụ xác thực quyền truy cập nhanh tức thì và chặn ghi danh trùng lặp.
* `idx_enrollments_student_status`: B-Tree Index trên `enrollments(student_id, status)` tối ưu cho truy vấn Dashboard cá nhân (`UC-STU-09`).
* `idx_enrollments_course_status`: B-Tree Index trên `enrollments(course_id, status)` hỗ trợ truy vấn thống kê theo khóa học của Giảng viên (`UC-INS-10`) và API `/internal/enrollments/metrics/course/{courseId}`, triệt tiêu hoàn toàn nguy cơ Full Table Scan.
* `idx_lesson_progress_enroll_lesson`: Unique Index trên `lesson_progress(enrollment_id, lesson_id)` phục vụ cập nhật nhịp tim xem video cực nhanh.
* `idx_lesson_progress_student_lesson`: Composite Index trên `lesson_progress(student_id, lesson_id)` hỗ trợ tra cứu trực tiếp vị trí dừng phát.
* `idx_lesson_progress_resume` (Partial Index): `CREATE INDEX idx_lesson_progress_resume ON lesson_progress(enrollment_id, updated_at DESC) WHERE status = 'IN_PROGRESS';` — **Tối ưu hóa đặc thù Database Architect:** Giảm 90% kích thước index so với index thông thường, triệt tiêu nguy cơ Index Bloat khi nhận nhịp tim Heartbeat liên tục, đồng thời duy trì hoàn hảo cơ chế **Heap-Only Tuples (HOT Update)** của PostgreSQL cho các hàng dữ liệu bài học đã hoàn thành.
* `idx_lesson_progress_enroll_order`: Composite B-Tree Index trên `lesson_progress(enrollment_id, lesson_order ASC)` hỗ trợ render danh mục đề cương và kiểm tra điều kiện mở khóa tuần tự (`UC-STU-04`).
* `idx_quiz_progress_enroll_quiz`: Unique Index trên `quiz_progress(enrollment_id, quiz_id)` phục vụ cập nhật kết quả thi bất đồng bộ.
* `idx_quiz_progress_student_quiz`: Composite Index trên `quiz_progress(student_id, quiz_id)` hỗ trợ tra cứu kết quả thi theo học viên.
* `idx_quiz_progress_enroll_order`: Composite B-Tree Index trên `quiz_progress(enrollment_id, item_order ASC)` hỗ trợ tính toán mở khóa tuần tự với bài thi Quiz.
* `idx_course_completions_course`: Composite B-Tree Index trên `course_completions(course_id, completed_at DESC)` hỗ trợ kết xuất báo cáo tỷ lệ hoàn thành theo thời gian cho Giảng viên (`UC-INS-10`) và Admin (`UC-ADM-07`).
* `idx_certificates_uuid`: Unique Hash/B-Tree Index trên `certificates(certificate_uuid)` phục vụ tra cứu xác thực văn bằng công khai theo mã UUID.
* `idx_certificates_student`: B-Tree Index trên `certificates(student_id)` phục vụ danh sách văn bằng đã nhận của học viên.
* `idx_certificates_course`: B-Tree Index trên `certificates(course_id)` phục vụ thống kê chứng chỉ đã cấp theo khóa học.
* `idx_outbox_events_status_created`: Partial Index `CREATE INDEX idx_outbox_events_pending ON outbox_events(created_at) WHERE status = 'PENDING';` hỗ trợ tác vụ Outbox Poller quét cực nhanh mà không scan toàn bảng.

---

## 4. Quy tắc Nghiệp vụ & Bất biến Miền (Business Invariants) {#section-4-invariants}

### 4.1. Danh mục Quy tắc Nghiệp vụ Trọng yếu {#business-rules}

* **`BR-STREAM-01` (Giới hạn luồng phát video đồng thời — Single Active Stream Mutex):**
  * Mỗi tài khoản học viên chỉ được phép có duy nhất **01 luồng phát video đang hoạt động (Active Stream)** tại một thời điểm trên toàn hệ sinh thái.
  * Quản lý phiên phát qua Redis key `stream:session:{studentId}` với TTL mặc định 30 giây.
  * Client bắt buộc phải gửi tín hiệu nhịp tim `POST /api/v1/lessons/{lessonId}/heartbeat` định kỳ **10 giây/lần** kèm `deviceId` để gia hạn khóa thêm 30 giây.
  * **Cơ chế Chiếm quyền phát (Stream Preemption & Takeover):** Khi học viên mở video trên Thiết bị B (qua `POST /api/v1/lessons/{lessonId}/playback-session`), hệ thống tự động ghi đè khóa phiên với thông tin Thiết bị B. Khi Thiết bị A gửi nhịp tim kế tiếp, hệ thống phát hiện phiên bị chiếm quyền $\rightarrow$ ngay lập tức trả về mã lỗi HTTP `409 Conflict` kèm mã lỗi nghiệp vụ `STREAM_TAKEN_OVER`. Trình phát trên Thiết bị A lập tức tạm dừng (Pause) và hiển thị hộp thoại cảnh báo.
  * **Thời hạn Hiệu lực Động của Pre-signed URL (Dynamic TTL):** MinIO Pre-signed URL cấp cho Video Player được tính toán thời hạn sống theo công thức: $\text{TTL} = \max(900, \text{durationSeconds} + 1800)$ (tối thiểu 15 phút, hoặc thời lượng video cộng thêm 30 phút đệm). Điều này triệt tiêu hoàn toàn nguy cơ phát sinh lỗi HTTP 403 Forbidden giữa chừng khi trình duyệt gửi các HTTP Range Request tiếp theo cho video dài.
  * **Khả năng Chịu lỗi Redis Mutex (Fail-Open Graceful Degradation):** Trường hợp cụm Redis gặp sự cố kết nối (Down / Network Partition), Enrollment Service chuyển sang chế độ suy giảm êm dịu (Fail-Open): ghi log cảnh báo `WARN`, phát tín hiệu đo lường Prometheus, nhưng **vẫn cấp Pre-signed URL để học viên tiếp tục học**, ưu tiên trải nghiệm học tập liên tục của người dùng hơn việc siết chặt bản quyền trong thời gian sự cố hạ tầng.

* **`BR-PROGRESS-01` (Ngưỡng hoàn thành bài học):**
  * Đối với bài học dạng **Video**: Hệ thống tự động ghi nhận là Hoàn thành (`COMPLETED`) khi tổng thời lượng xem tích lũy của học viên đạt từ **$90\%$** thời lượng video trở lên (`duration_seconds * 0.9`).
  * Đối với bài học dạng **Reading**: Hệ thống ghi nhận hoàn thành khi học viên cuộn đến cuối nội dung hoặc chủ động nhấn nút xác nhận hoàn thành bài đọc (`POST /api/v1/lessons/{lessonId}/complete`).
  * Trạng thái bài học đã hoàn thành mang tính bảo lưu, không bao giờ bị suy giảm ngược lại khi xem lại.

* **`BR-PROGRESS-02` (Điều kiện hoàn thành khóa học):**
  * Khóa học chỉ được chuyển sang trạng thái Hoàn thành (`COURSE_COMPLETED`) khi và chỉ khi:
    1. $100\%$ số lượng bài học (Video & Reading) trong đề cương đạt trạng thái `COMPLETED` theo `BR-PROGRESS-01`.
    2. $100\%$ số lượng bài kiểm tra trắc nghiệm (Quiz) trong đề cương đạt trạng thái Đạt (`passed = true` với điểm số $\ge$ Passing Score theo `BR-QUIZ-02`).

* **`BR-PROGRESS-03` (Tính Bất biến & Quy trình Phát hành Giấy chứng nhận 2 Giai đoạn):**
  * Giấy chứng nhận hoàn thành khóa học (`certificates`) được hệ thống sinh tự động duy nhất một lần kèm mã `certificate_uuid` và mốc thời gian hoàn thành cố định.
  * Bản ghi này có tính chất **Bất biến tuyệt đối (Immutable)**. Mọi thay đổi về sau của khóa học (kể cả khi giảng viên cập nhật đề cương thêm bài học mới hoặc khóa học bị gỡ bỏ) đều không được phép thu hồi, sửa đổi hay làm mất hiệu lực của chứng chỉ đã cấp.
  * **Quy trình Kết xuất PDF Bất đồng bộ qua RabbitMQ (Two-Phase Execution):**
    1. **Pha 1 (Xác nhận & Cấp mã định danh):** Khi học viên hoàn thành 100% khóa học, hệ thống lập tức khởi tạo bản ghi `certificates` (`pdf_s3_key = NULL`, `pdf_status = 'PENDING'`) và ghi Transactional Outbox sự kiện `COURSE_COMPLETED`. API phản hồi thành công ngay cho Client (`< 100ms`).
    2. **Pha 2 (Worker Kết xuất PDF & Hoàn tất Phát hành):** Hàng đợi nội bộ `enrollment.certificate.render.queue` tiêu thụ message từ `COURSE_COMPLETED`. Worker ngầm tiến hành render file PDF (chèn font chữ chuẩn, logo, thông tin học viên và mã QR xác thực), tải tệp lên MinIO S3 bucket `lms-attachments-private`, cập nhật Object Key tĩnh vào cột `certificates.pdf_s3_key` (ví dụ: `certificates/{uuid}.pdf`) và chuyển `certificates.pdf_status = 'READY'`. Ngay sau khi lưu CSDL thành công, Worker ghi Outbox phát hành sự kiện chính thức **`CERTIFICATE_ISSUED`** (chứa `certificateUuid`, `pdfS3Key`, và `downloadEndpoint`) để Notification Service gửi email chúc mừng (bảo đảm tệp PDF đã sẵn sàng 100% trên MinIO và liên kết tải là vĩnh viễn/không bị chết do TTL của Pre-signed URL).

* **`BR-PROGRESS-04` (Xử lý tiến độ khi đề cương cập nhật bài học & Quiz mới):**
  * Khi nhận sự kiện RabbitMQ `COURSE_UPDATED` (kèm danh sách delta `addedLessonIds`, `removedLessonIds`, `addedQuizIds`, `removedQuizIds` từ Course Service theo `UC-ADM-02` / Shadow Draft):
    * **Đối với học viên đã hoàn thành và nhận chứng chỉ:** Giữ nguyên giá trị chứng chỉ bất biến (`BR-PROGRESS-03`), trạng thái ghi danh vẫn là `COMPLETED`, gửi thông báo gợi ý học bài mới nếu có nhu cầu.
    * **Đối với học viên đang học (`ACTIVE`):**
      * Khởi tạo bản ghi `lesson_progress` mới cho các bài học mới thêm (`addedLessonIds`) với trạng thái `NOT_STARTED`.
      * Khởi tạo bản ghi `quiz_progress` mới cho các bài quiz mới thêm (`addedQuizIds`) với `passed = false, attempt_count = 0, best_score = 0.00`.
      * Xóa các bản ghi tương ứng của bài học bị loại bỏ (`removedLessonIds`) và bài quiz bị loại bỏ (`removedQuizIds`).
      * Tính toán lại tỷ lệ phần trăm tiến độ tổng thể `progress_percent` dựa trên mẫu số mới toàn diện ($100\%$ video/reading và $100\%$ quiz).

### 4.2. Xử lý Tình huống Biên (Edge Cases) {#edge-cases}

* **Biên 1: Thiết bị mất mạng đột ngột khi đang học Video hoặc Bài đọc (Network Dropout):**
  * Client lưu mốc thời gian xem video hoặc trạng thái đọc bài cục bộ trên LocalStorage/IndexedDB.
  * Sau khi có mạng trở lại, Client gọi `POST /api/v1/progress/sync` để gửi mảng tiến độ tích lũy lên máy chủ. Hệ thống áp dụng kiểm tra nghiêm ngặt: giới hạn tối đa 50 phần tử (`@Size(min = 1, max = 50)`), thực thi theo cơ chế **Atomic Transaction** (All-or-Nothing). Đối với bài học Video, hệ thống chỉ cập nhật vị trí xem lớn hơn vị trí hiện tại và tự động đánh dấu hoàn thành nếu mốc xem mới thỏa mãn $\ge 90\%$; đối với bài học Reading, hệ thống ghi nhận hoàn thành nếu cờ `isCompleted = true`.
* **Biên 2: Người dùng nhấn nút "Ghi danh" 2 lần liên tiếp (Double-Click Submission & Idempotency):**
  * Được bảo vệ ở 2 tầng: Database Unique Constraint trên `(student_id, course_id)` và khối xử lý `try-catch` bắt `DataIntegrityViolationException`. Lời gọi thứ 2 (hoặc mạng retry) phát hiện học viên đã có bản ghi `ACTIVE` sẽ trả về mã HTTP `200 OK` (kèm dữ liệu bản ghi ghi danh hiện tại) thay vì ném lỗi `409 Conflict`, đảm bảo tính Idempotent tuyệt đối cho giao diện người dùng. (Mã lỗi `409 ALREADY_ENROLLED` chỉ trả về khi có xung đột trạng thái bất thường).
* **Biên 3: Học viên đạt 100% video nhưng bài Quiz nộp sau cùng:**
  * Việc thẩm định điều kiện `BR-PROGRESS-02` được kích hoạt đồng thời tại cả 2 ngõ vào: khi gọi API `POST /api/v1/lessons/{lessonId}/complete` và khi Consumer tiếp nhận sự kiện `QUIZ_SUBMITTED` từ RabbitMQ. Bất kỳ ngõ nào hoàn thành mảnh ghép cuối cùng đều sẽ kích hoạt quy trình cấp chứng chỉ và phát hành event một cách trơn tru.

---

## 5. Hợp đồng RESTful API Chính (API Contracts) {#section-5-api}

### 5.1. Danh mục Public REST APIs (`/api/v1/**`) {#api-public-list}
Các API công khai đi qua API Gateway, yêu cầu bắt buộc có tiền tố `/api/v1/...` ([ADR-005](../adr/ADR-005.md)) và đã được Gateway xác thực JWT:

| Method | Đường dẫn URI | Phân quyền (RBAC) | Tóm tắt Chức năng | Use Cases |
| :--- | :--- | :--- | :--- | :---: |
| `POST` | `/api/v1/courses/{courseId}/enroll` | `ROLE_STUDENT` | Ghi danh tham gia khóa học (1-Click, Idempotent 200 OK khi gửi lại) | `UC-STU-01` |
| `GET` | `/api/v1/courses/{courseId}/progress` | `ROLE_STUDENT` | Lấy tiến độ học tập chi tiết của khóa học (Cây bài giảng & Quiz, trạng thái hoàn thành và mở khóa tuần tự) | `UC-STU-02`, `UC-STU-04` |
| `GET` | `/api/v1/courses/{courseId}/enrollment-status` | Public / `ROLE_STUDENT` | Tra cứu nhanh trạng thái ghi danh đơn lẻ cho màn hình Course Detail | `UC-STU-01`, `UC-GUEST-01` |
| `POST` | `/api/v1/lessons/{lessonId}/playback-session` | `Public (Free Preview)`<br>/ `ROLE_STUDENT` | Khởi tạo phiên phát video, chiếm khóa Redis Mutex & lấy mốc dừng xem (Hỗ trợ Khách học thử) | `UC-STU-02` |
| `POST` | `/api/v1/lessons/{lessonId}/heartbeat` | `ROLE_STUDENT` | Duy trì phiên phát độc quyền (10s) & đồng bộ thời lượng xem (Debounce 60s) | `UC-STU-03` |
| `POST` | `/api/v1/lessons/{lessonId}/complete` | `ROLE_STUDENT` | Đánh dấu hoàn thành bài học & kiểm tra mở khóa bài kế tiếp | `UC-STU-04` |
| `POST` | `/api/v1/progress/sync` | `ROLE_STUDENT` | Đồng bộ hàng loạt tiến độ học offline khi có mạng lại (Monotonic Guard, tối đa 50 items) | `UC-STU-03` |
| `GET` | `/api/v1/me/enrollments` | `ROLE_STUDENT` | Lấy danh sách khóa học và tiến độ cá nhân của học viên (Phân trang) | `UC-STU-09` |
| `GET` | `/api/v1/certificates/{certificateUuid}` | Public / Authenticated | Tra cứu và lấy liên kết tải Giấy chứng nhận hoàn thành theo UUID bất biến | `UC-STU-10` |

### 5.2. Danh mục Internal OpenFeign APIs (`/internal/**`) {#api-internal-list}
Các API nội bộ phục vụ giao tiếp trực tiếp giữa các microservices qua mạng Docker `lms-app-net`, bị API Gateway chặn tuyệt đối từ Internet:

| Method | Đường dẫn URI | Caller Service | Mục đích Gọi | Cấu hình Fallback / Timeout |
| :--- | :--- | :--- | :--- | :--- |
| `GET` | `/internal/enrollments/check` | `assessment-service`,<br>`community-service` | Kiểm tra học viên đã ghi danh hợp lệ trước khi mở bài thi Quiz hoặc cho phép đánh giá/Q&A; Thẩm định mở khóa tuần tự (`quizId`) | Timeout: 2s; Fail-Closed (`enrolled = false, isUnlocked = false`) |
| `GET` | `/internal/enrollments/metrics/course/{courseId}` | `course-service` (BFF) | Lấy tổng số ghi danh, số học viên hoàn thành và tiến độ TB của khóa học | Timeout: 2s; Trả về giá trị mặc định 0 |
| `GET` | `/internal/enrollments/metrics/platform` | API Gateway (Admin BFF) | Lấy tổng lượt ghi danh toàn hệ thống và tỷ lệ hoàn thành phục vụ `UC-ADM-07` | Timeout: 3s; Fallback trả về số liệu cache |

---

### 5.3. Đặc tả Chi tiết Từng Endpoint Cốt lõi {#api-endpoint-details}

* **Quy chuẩn Tham số Truy vấn Phân trang & Sắp xếp (Standard Pagination & Sorting Query Parameters):**
  * `page`: Số thứ tự trang (Zero-indexed, bắt đầu từ `0`, mặc định: `0`).
  * `size`: Số bản ghi trên mỗi trang (mặc định: `20`, tối đa: `100`).
  * `sort`: Tiêu chí sắp xếp cú pháp `<field>,<direction>` (`asc` hoặc `desc`, ví dụ: `?sort=createdAt,desc` hoặc `?sort=updatedAt,desc`).
* **Quy chuẩn Định dạng Thời gian (Timestamp Standard):** Toàn bộ trường ngày giờ (`created_at`, `updated_at`, `enrolled_at`, `completed_at`, v.v.) trong Request/Response DTO và Message Payload bắt buộc tuân thủ chuẩn **ISO 8601 UTC** (`yyyy-MM-dd'T'HH:mm:ss'Z'`).
* **Quy chuẩn Phản hồi Lỗi (Error Standardization per ADR-009 & RFC 7807 / RFC 9457):** Mọi phản hồi lỗi $4xx$ và $5xx$ bắt buộc mang header `Content-Type: application/problem+json` và cấu trúc chuẩn RFC 7807 / RFC 9457 với các trường mở rộng `code`, `timestamp`, `invalidParams` (nếu có lỗi validation), loại bỏ hoàn toàn dấu vết Stack Trace nội bộ.

#### 5.3.1. Endpoint: `POST /api/v1/courses/{courseId}/enroll` (Ghi danh khóa học — UC-STU-01)
* **Mô tả:** Học viên đăng ký tham gia khóa học. Khởi tạo bản ghi `enrollments` ($0\%$), gọi OpenFeign sang Course Service lấy cấu trúc đề cương và cờ `is_sequential` để khởi tạo `lesson_progress` và `quiz_progress`, ghi Transactional Outbox sự kiện `ENROLLMENT_CREATED`.
* **Cơ chế Idempotent (Chống click đúp):** Nếu học viên đã có bản ghi ghi danh với trạng thái `ACTIVE` cho khóa học này, hệ thống sẽ trả về ngay mã HTTP `200 OK` chứa thông tin bản ghi hiện tại thay vì báo lỗi xung đột.
* **Headers:**
  * `Authorization: Bearer <JWT>`
  * `X-User-Id: <student_uuid>` (Gateway forward)
  * `X-User-Roles: ROLE_STUDENT`
* **Request Body:** Không yêu cầu (`None` / Empty body `{}`).
* **Response Thành công (HTTP 201 Created khi tạo mới, hoặc HTTP 200 OK nếu đã ghi danh trước đó):**
```json
{
  "success": true,
  "data": {
    "enrollmentId": "8f3b2a1c-4d5e-6f7a-8b9c-0d1e2f3a4b5c",
    "courseId": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
    "status": "ACTIVE",
    "isSequential": false,
    "progressPercent": 0.00,
    "enrolledAt": "2026-09-13T09:30:00Z"
  }
}
```
* **Mã lỗi thường gặp:**
  * `400 Bad Request`: Khóa học chưa xuất bản (`COURSE_NOT_PUBLISHED`).
  * `409 Conflict`: Bản ghi ghi danh đang trong trạng thái bị khóa hoặc hủy không hợp lệ (`ALREADY_ENROLLED`).
  * `503 Service Unavailable`: Dịch vụ Course Service tạm thời gián đoạn khi lấy đề cương (`COURSE_SERVICE_UNAVAILABLE`).

#### 5.3.2. Endpoint: `GET /api/v1/courses/{courseId}/progress` (Lấy Tiến độ Học tập Toàn diện Khóa học — UC-STU-02, UC-STU-04)
* **Mô tả:** Lấy toàn bộ cây tiến độ học tập chi tiết của học viên trong một khóa học cụ thể. Cung cấp danh sách trạng thái từng bài học (Video & Reading) và từng bài thi trắc nghiệm (Quiz), tính toán trạng thái mở khóa (`isUnlocked`) theo chế độ học tuần tự (`is_sequential`), phục vụ giao diện Course Learning Workspace hiển thị checkmark hoàn thành (✅) và ổ khóa tuần tự (🔒 / 🔓).
* **Headers:**
  * `Authorization: Bearer <JWT>`
  * `X-User-Id: <student_uuid>`
  * `X-User-Roles: ROLE_STUDENT`
* **Response Thành công (HTTP 200 OK):**
```json
{
  "success": true,
  "data": {
    "enrollmentId": "8f3b2a1c-4d5e-6f7a-8b9c-0d1e2f3a4b5c",
    "courseId": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
    "status": "ACTIVE",
    "isSequential": true,
    "progressPercent": 45.50,
    "enrolledAt": "2026-09-10T08:00:00Z",
    "lastAccessedAt": "2026-09-13T09:30:00Z",
    "lastAccessedLessonId": "a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d",
    "lessons": [
      {
        "lessonId": "a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d",
        "chapterId": "c1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d",
        "lessonType": "VIDEO",
        "lessonOrder": 1,
        "status": "COMPLETED",
        "lastPositionSeconds": 600,
        "durationSeconds": 600,
        "isUnlocked": true,
        "completedAt": "2026-09-12T14:20:00Z"
      },
      {
        "lessonId": "b2c3d4e5-f6a7-8b9c-0d1e-2f3a4b5c6d7e",
        "chapterId": "c1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d",
        "lessonType": "VIDEO",
        "lessonOrder": 2,
        "status": "IN_PROGRESS",
        "lastPositionSeconds": 245,
        "durationSeconds": 900,
        "isUnlocked": true,
        "completedAt": null
      },
      {
        "lessonId": "c3d4e5f6-a7b8-9c0d-1e2f-3a4b5c6d7e8f",
        "chapterId": "c1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d",
        "lessonType": "READING",
        "lessonOrder": 3,
        "status": "NOT_STARTED",
        "lastPositionSeconds": 0,
        "durationSeconds": 0,
        "isUnlocked": false,
        "completedAt": null
      }
    ],
    "quizzes": [
      {
        "quizId": "9fa85f64-5717-4562-b3fc-2c963f66afa6",
        "chapterId": "c1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d",
        "itemOrder": 4,
        "passed": false,
        "bestScore": 0.00,
        "attemptCount": 0,
        "isUnlocked": false,
        "completedAt": null
      }
    ]
  }
}
```
* **Quy chuẩn Ghép cây Tiến độ Tuần tự cho Client (Web/Mobile):**
  > [!TIP]
  > DTO phản hồi phân tách 2 mảng `lessons` và `quizzes` nhằm tối ưu hóa quan hệ dữ liệu và cấu trúc DTO. Phía Client (Web/Mobile Learning Workspace) sẽ gom nhóm theo từng `chapterId`, sau đó trộn (merge) danh sách bài học và bài quiz trong chương lại, rồi sắp xếp tăng dần theo trường thứ tự (`lessonOrder` và `itemOrder` kế thừa `sequence_order` từ đề cương) để hiển thị thành một Timeline học tập tuần tự liền mạch và trực quan (ví dụ: Bài 1 [Video] $\rightarrow$ Bài 2 [Reading] $\rightarrow$ Bài 3 [Quiz] $\rightarrow$ Bài 4 [Video]).
* **Mã lỗi thường gặp:**
  * `403 Forbidden`: Học viên chưa ghi danh khóa học này (`NOT_ENROLLED`).
  * `404 Not Found`: Không tìm thấy bản ghi ghi danh hoặc khóa học (`RESOURCE_NOT_FOUND`).

#### 5.3.3. Endpoint: `GET /api/v1/courses/{courseId}/enrollment-status` (Tra cứu Nhanh Trạng thái Ghi danh Đơn lẻ — UC-STU-01, UC-GUEST-01)
* **Mô tả:** Cung cấp endpoint gọn nhẹ phục vụ màn hình Course Detail công khai trên Web/Mobile. Cho phép Client kiểm tra nhanh xem học viên hiện tại đã ghi danh khóa học hay chưa để hiển thị nút "Vào học ngay" thay vì "Ghi danh".
* **Headers:**
  * `Authorization: Bearer <JWT>` (Tùy chọn nếu người dùng đã đăng nhập; nếu Anonymous thì trả về `isEnrolled: false`)
  * `X-User-Id: <student_uuid>` (Gateway forward nếu đã đăng nhập)
* **Response Thành công (HTTP 200 OK):**
```json
{
  "success": true,
  "data": {
    "courseId": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
    "isEnrolled": true,
    "enrollmentId": "8f3b2a1c-4d5e-6f7a-8b9c-0d1e2f3a4b5c",
    "status": "ACTIVE",
    "progressPercent": 45.50
  }
}
```

#### 5.3.4. Endpoint: `POST /api/v1/lessons/{lessonId}/playback-session` (Control Plane Khởi tạo Phiên phát Video — UC-STU-02)
* **Mô tả:** Khởi tạo phiên phát video bài giảng. Thẩm định quyền ghi danh (hoặc quyền xem học thử Free Preview), kiểm tra điều kiện mở khóa tuần tự (`is_sequential`), chiếm khóa độc quyền Redis Mutex `stream:session:{studentId}` theo `BR-STREAM-01` (với cơ chế Fail-Open nếu Redis gián đoạn), gọi OpenFeign Course Service lấy Pre-signed URL từ MinIO với **Dynamic TTL** và trả về kèm mốc dừng xem gần nhất.
* **Lý do Kiến trúc Dùng POST thay vì GET:** Thao tác xin phiên phát làm thay đổi trạng thái server (State Mutation) bằng cách chiếm khóa Redis Mutex và ngắt phiên xem trên thiết bị khác (`Preemption`). Dùng phương thức `POST` tuân thủ nghiêm ngặt chuẩn HTTP RFC 7231 / RFC 9110, loại bỏ hoàn toàn nguy cơ link pre-fetching của trình duyệt hoặc web proxy tự động kích hoạt làm đá văng luồng xem của người dùng.
* **Thời hạn Hiệu lực Động của Pre-signed URL (Dynamic TTL):**
  * TTL của Pre-signed URL MinIO được tính toán động: $\text{TTL} = \max(900, \text{durationSeconds} + 1800)$. 
  * Đảm bảo với video có độ dài lớn (ví dụ 60 phút), URL có hạn dùng 90 phút, triệt tiêu hoàn toàn nguy cơ phát sinh lỗi `403 Forbidden` khi trình duyệt gửi các HTTP Range Request tiếp theo.
* **Xử lý Luồng Học thử (Free Preview - UC-GUEST-02):**
  * Khi người dùng đã ghi danh (`status == 'ACTIVE'`): Hệ thống thẩm định mở khóa bài học, thực thi chiếm khóa Redis Mutex, gọi Course Service lấy video URL, trả về kèm `lastStopPosition`.
  * Khi người dùng chưa ghi danh (hoặc Khách vãng lai): Enrollment Service gọi Course Service `GET /internal/lessons/{lessonId}/video-url`. Course Service kiểm tra cờ `is_free_preview` của bài học trong `course_db.lessons`:
    * Nếu `is_free_preview == true`: Cấp Dynamic Pre-signed URL xem thử (nếu có `studentId` vẫn quản lý Redis Mutex để chống lạm dụng; nếu là Khách vãng lai `studentId == null`, phát trực tiếp mà không lưu tiến độ).
    * Nếu `is_free_preview == false`: Bị từ chối và trả về mã lỗi `403 Forbidden` (`NOT_ENROLLED`).
* **Headers:**
  * `Authorization: Bearer <JWT>` (Bắt buộc cho bài học thường; Tùy chọn nếu bài học là Free Preview)
  * `X-User-Id: <student_uuid>` (Gateway forward, có thể null nếu Khách vãng lai)
* **Request Body:**
```json
{
  "deviceId": "web-chrome-mac-01"
}
```
* **Response Thành công (HTTP 200 OK):**
```json
{
  "success": true,
  "data": {
    "lessonId": "a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d",
    "sessionId": "987e6543-e21b-43d2-b654-426614174000",
    "videoSourceType": "MINIO",
    "playbackUrl": "https://storage.lms.internal/lms-videos-private/courses/c1/l1.mp4?X-Amz-Signature=...",
    "lastStopPosition": 245,
    "durationSeconds": 600,
    "heartbeatIntervalSeconds": 10,
    "isFreePreview": false
  }
}
```
* **Mã lỗi thường gặp:**
  * `403 Forbidden`: Chưa ghi danh khóa học và bài học không phải Free Preview (`NOT_ENROLLED`).
  * `403 Forbidden`: Bài học bị khóa do chưa hoàn thành các bài học trước trong chế độ học tuần tự (`LESSON_LOCKED`).
  * `503 Service Unavailable`: Course Service bị sự cố hoặc Circuit Breaker đang OPEN (`COURSE_SERVICE_UNAVAILABLE`).

#### 5.3.5. Endpoint: `POST /api/v1/lessons/{lessonId}/heartbeat` (Duy trì Luồng & Đồng bộ Nhịp tim — UC-STU-03)
* **Mô tả:** Trình phát Client gửi định kỳ mỗi 10 giây để gia hạn phiên phát trên Redis và cập nhật vị trí xem video hiện tại. Nếu phát hiện bị thiết bị khác chiếm quyền $\rightarrow$ Báo lỗi `409 Conflict`.
* **Cơ chế Debounce / Write-Behind tối ưu I/O:**
  * Nhịp tim 10s lưu đệm vào Redis Hash `stream:progress:{studentId}:{lessonId}`.
  * Hệ thống chỉ ghi xuống PostgreSQL `lesson_progress` định kỳ mỗi 60 giây một lần (hoặc khi vị trí xem đạt $\ge 90\%$ hoàn thành, hoặc khi tạm dừng/thoát) bằng câu lệnh SQL nguyên tử `GREATEST()`, giảm tải ghi cho CSDL tới 84%.
* **Headers:**
  * `Authorization: Bearer <JWT>`
  * `X-User-Id: <student_uuid>`
* **Request Body:**
```json
{
  "sessionId": "987e6543-e21b-43d2-b654-426614174000",
  "deviceId": "web-chrome-mac-01",
  "currentPositionSeconds": 255,
  "durationSeconds": 600
}
```
* **Response Thành công (HTTP 200 OK):**
```json
{
  "success": true,
  "data": {
    "acknowledged": true,
    "nextHeartbeatSeconds": 10,
    "isCompleted": false
  }
}
```
* **Response Xung đột Bị chiếm quyền (HTTP 409 Conflict — Chuẩn hóa RFC 7807 & ADR-009):**
```json
{
  "type": "https://api.lms.com/errors/concurrent-stream",
  "title": "Stream Taken Over",
  "status": 409,
  "detail": "Tài khoản của bạn đang phát video trên một thiết bị khác. Phiên phát này đã bị tạm dừng.",
  "instance": "/api/v1/lessons/a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d/heartbeat",
  "code": "STREAM_TAKEN_OVER",
  "timestamp": "2026-09-13T09:35:10Z"
}
```

#### 5.3.6. Endpoint: `POST /api/v1/lessons/{lessonId}/complete` (Đánh dấu Hoàn thành Bài học — UC-STU-04)
* **Mô tả:** Đánh dấu hoàn thành bài học khi xem $\ge 90\%$ hoặc đọc hết bài viết Reading. Kiểm tra mở khóa bài học tiếp theo và thẩm định điều kiện hoàn thành khóa học (`BR-PROGRESS-02`).
* **Request Body:** Không yêu cầu (`None` / Empty body `{}`).
* **Response Thành công (Chưa xong toàn bộ khóa - HTTP 200 OK):**
```json
{
  "success": true,
  "data": {
    "lessonId": "a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d",
    "lessonStatus": "COMPLETED",
    "progressPercent": 85.50,
    "nextUnlockedLessonId": "b2c3d4e5-f6a7-8b9c-0d1e-2f3a4b5c6d7e",
    "isCourseCompleted": false
  }
}
```
* **Response Thành công (Hoàn thành 100% Khóa học & Cấp Chứng chỉ - HTTP 200 OK):**
```json
{
  "success": true,
  "data": {
    "lessonId": "a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d",
    "lessonStatus": "COMPLETED",
    "progressPercent": 100.00,
    "isCourseCompleted": true,
    "certificate": {
      "certificateUuid": "550e8400-e29b-41d4-a716-446655440000",
      "pdfStatus": "PENDING",
      "issuedAt": "2026-09-13T09:40:00Z",
      "certificateUrl": "https://api.lms.com/api/v1/certificates/550e8400-e29b-41d4-a716-446655440000"
    }
  }
}
```

#### 5.3.7. Endpoint: `POST /api/v1/progress/sync` (Đồng bộ Tiến độ Hàng loạt khi Offline có mạng lại — UC-STU-03)
* **Mô tả:** Tiếp nhận mảng dữ liệu tiến độ học viên tích lũy trong bộ nhớ cục bộ (LocalStorage/IndexedDB) khi bị mất mạng đột ngột (hỗ trợ cả bài học Video và bài đọc Reading).
* **Nguyên tắc Giao dịch & Ràng buộc Kỹ thuật:**
  * **Giới hạn số lượng:** `@Valid @Size(min = 1, max = 50)` — Mảng `syncItems` chứa tối đa 50 phần tử nhằm chống cạn kiệt tài nguyên CSDL.
  * **Ngữ nghĩa Giao dịch Nguyên tử (Atomic All-or-Nothing):** Nếu có bất kỳ `lessonId` nào sai lệch (không thuộc `courseId`), toàn bộ giao dịch bị rollback và trả về `400 Bad Request` kèm mảng `invalidParams`.
  * **Monotonic Progress Guard & Phân loại bài học:**
    * Với bài học `VIDEO`: Chỉ cập nhật nếu `lastPositionSeconds` mới lớn hơn vị trí hiện tại trong CSDL (chống lùi tiến độ) và tự động đánh dấu hoàn thành nếu mốc xem mới đạt $\ge 90\%$.
    * Với bài học `READING`: Ghi nhận hoàn thành (`status = 'COMPLETED'`) khi cờ `isCompleted = true`, đồng thời lưu vết `completed_at`.
* **Headers:**
  * `Authorization: Bearer <JWT>`
  * `X-User-Id: <student_uuid>`
* **Request Body:**
```json
{
  "courseId": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
  "deviceId": "web-chrome-mac-01",
  "syncItems": [
    {
      "lessonId": "a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d",
      "lessonType": "VIDEO",
      "lastPositionSeconds": 545,
      "durationSeconds": 600,
      "isCompleted": false,
      "clientTimestamp": "2026-09-13T09:38:00Z"
    },
    {
      "lessonId": "b2c3d4e5-f6a7-8b9c-0d1e-2f3a4b5c6d7e",
      "lessonType": "READING",
      "lastPositionSeconds": 0,
      "durationSeconds": 0,
      "isCompleted": true,
      "clientTimestamp": "2026-09-13T09:42:00Z"
    }
  ]
}
```
* **Response Thành công (HTTP 200 OK):**
```json
{
  "success": true,
  "data": {
    "syncedCount": 2,
    "courseProgressPercent": 87.50,
    "isCourseCompleted": false,
    "syncedAt": "2026-09-13T09:45:00Z"
  }
}
```
* **Response Lỗi Dữ liệu Không Hợp lệ (HTTP 400 Bad Request — Chuẩn hóa RFC 7807, RFC 9457 & ADR-009):**
```json
{
  "type": "https://api.lms.com/errors/invalid-sync-payload",
  "title": "Invalid Sync Payload",
  "status": 400,
  "detail": "Dữ liệu đồng bộ offline chứa các mục không hợp lệ hoặc mã bài học không thuộc về khóa học chỉ định.",
  "instance": "/api/v1/progress/sync",
  "code": "INVALID_SYNC_PAYLOAD",
  "timestamp": "2026-09-13T09:45:00Z",
  "invalidParams": [
    {
      "field": "syncItems[1].lessonId",
      "message": "Mã bài học không thuộc về đề cương khóa học chỉ định",
      "rejectedValue": "b2c3d4e5-f6a7-8b9c-0d1e-2f3a4b5c6d7e"
    }
  ]
}
```

#### 5.3.8. Endpoint: `GET /api/v1/me/enrollments` (Bảng Điều khiển Học tập Cá nhân — UC-STU-09)
* **Mô tả:** Lấy danh sách các khóa học học viên đã ghi danh kèm % tiến độ hiện tại, bài học đang học dở gần nhất để hiển thị nút "Học tiếp", và trạng thái chứng chỉ. Hỗ trợ phân trang chuẩn Spring Data.
* **Tham số Phân trang & Sắp xếp:**
  * `page`: Số thứ tự trang (mặc định: `0`).
  * `size`: Số bản ghi trên mỗi trang (mặc định: `20`, tối đa: `100`).
  * `status`: Lọc theo trạng thái (`ACTIVE`, `COMPLETED` - tùy chọn).
  * `sort`: Tiêu chí sắp xếp (mặc định: `updatedAt,desc`).
* **Headers:**
  * `Authorization: Bearer <JWT>`
  * `X-User-Id: <student_uuid>`
* **Response Thành công (HTTP 200 OK):**
```json
{
  "success": true,
  "data": [
    {
      "enrollmentId": "8f3b2a1c-4d5e-6f7a-8b9c-0d1e2f3a4b5c",
      "courseId": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
      "status": "ACTIVE",
      "progressPercent": 65.50,
      "enrolledAt": "2026-09-10T08:00:00Z",
      "lastAccessedAt": "2026-09-13T09:30:00Z",
      "lastLesson": {
        "lessonId": "a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d",
        "lastPositionSeconds": 245,
        "durationSeconds": 600
      },
      "certificate": null
    }
  ],
  "pagination": {
    "page": 0,
    "size": 20,
    "totalElements": 5,
    "totalPages": 1,
    "last": true
  }
}
```

#### 5.3.9. Endpoint: `GET /api/v1/certificates/{certificateUuid}` (Tra cứu & Tải Chứng chỉ — UC-STU-10)
* **Mô tả:** Tra cứu thông tin Giấy chứng nhận hoàn thành theo UUID công khai bất biến. Phục vụ học viên tải tệp PDF hoặc nhà tuyển dụng xác minh văn bằng trực tuyến.
* **Response Thành công khi PDF đã sẵn sàng (HTTP 200 OK):**
```json
{
  "success": true,
  "data": {
    "certificateUuid": "550e8400-e29b-41d4-a716-446655440000",
    "courseId": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
    "courseTitle": "Lập trình Microservices với Spring Boot & Docker",
    "studentId": "987e6543-e21b-43d2-b654-426614174111",
    "studentName": "Đinh Thị Nguyệt Thanh",
    "issuedAt": "2026-09-13T09:40:00Z",
    "status": "ACTIVE",
    "pdfStatus": "READY",
    "pdfDownloadUrl": "https://storage.lms.internal/lms-attachments-private/certificates/550e8400-e29b-41d4-a716-446655440000.pdf?X-Amz-Signature=...",
    "verificationUrl": "https://lms.com/verify/550e8400-e29b-41d4-a716-446655440000"
  }
}
```
* **Cơ chế Sinh Pre-signed URL Động (On-the-fly Presigning):** Khi `pdfStatus == "READY"`, API trích xuất `pdf_s3_key` từ CSDL và dùng MinIO S3 Client sinh Pre-signed URL mới có thời hạn hiệu lực 15 phút gán vào `pdfDownloadUrl`. Cơ chế này loại bỏ hoàn toàn nguy cơ "link chết" do hết hạn chữ ký mà không cần lưu URL động vào CSDL.
* **Lưu ý Trạng thái Bất đồng bộ (Async PDF Handling):** Trường hợp học viên truy vấn ngay lúc Worker đang render file PDF (sau khi nhận response bài học cuối), API trả về `pdfStatus: "PROCESSING"` (hoặc `"PENDING"`) và `pdfDownloadUrl: null` để giao diện Web hiển thị thông báo chờ; sau khi Worker hoàn tất tải lên MinIO và cập nhật `pdf_status = 'READY'`, các lần gọi tiếp theo sẽ nhận được liên kết tải hợp lệ. Trường hợp Worker xử lý lỗi vượt ngưỡng retry, `pdfStatus` chuyển thành `"FAILED"`.

#### 5.3.10. Endpoint: `GET /internal/enrollments/check` (Internal Check cho Service khác & Thẩm định Mở khóa Tuần tự)
* **Mô tả:** Phục vụ Assessment Service kiểm tra quyền thi Quiz (`UC-STU-07`) kèm thẩm định điều kiện mở khóa tuần tự (`quizId`), và Community Service kiểm tra quyền tham gia thảo luận Q&A (`UC-STU-05`) cũng như quyền viết Đánh giá/Review khóa học khi tiến độ $\ge 50\%$ (`UC-STU-06`).
* **Query Parameters:** 
  * `studentId=<UUID>` (Bắt buộc)
  * `courseId=<UUID>` (Bắt buộc)
  * `quizId=<UUID>` (Tùy chọn: phục vụ thẩm định điều kiện mở khóa bài thi tuần tự cho Assessment Service)
* **Response Thành công (HTTP 200 OK):**
```json
{
  "isEnrolled": true,
  "enrollmentStatus": "ACTIVE",
  "progressPercent": 75.00,
  "isUnlocked": true,
  "lockedReason": null,
  "enrolledAt": "2026-09-10T08:00:00Z"
}
```
* **Response Từ chối do Khóa Tuần tự (HTTP 200 OK với isUnlocked = false):**
```json
{
  "isEnrolled": true,
  "enrollmentStatus": "ACTIVE",
  "progressPercent": 40.00,
  "isUnlocked": false,
  "lockedReason": "PREVIOUS_LESSON_INCOMPLETE",
  "enrolledAt": "2026-09-10T08:00:00Z"
}
```
* **Response Khi Chưa Ghi Danh (HTTP 200 OK với isEnrolled = false):**
```json
{
  "isEnrolled": false,
  "enrollmentStatus": null,
  "progressPercent": 0.00,
  "isUnlocked": false,
  "lockedReason": "NOT_ENROLLED",
  "enrolledAt": null
}
```

#### 5.3.11. Endpoint: `GET /internal/enrollments/metrics/course/{courseId}` (Metrics Giảng viên — UC-INS-10)
* **Mô tả:** Phục vụ Course Service / Giảng viên tổng hợp số liệu tiến độ của học viên trong khóa học.
* **Response Thành công (HTTP 200 OK):**
```json
{
  "courseId": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
  "totalEnrolled": 1250,
  "activeLearners": 820,
  "completedCount": 430,
  "completionRatePercent": 34.40,
  "averageProgressPercent": 58.75
}
```

#### 5.3.12. Endpoint: `GET /internal/enrollments/metrics/platform` (Metrics Toàn sàn — UC-ADM-07)
* **Mô tả:** Phục vụ API Gateway (Admin BFF) lấy tổng lượt ghi danh toàn hệ thống và tỷ lệ hoàn thành trung bình toàn sàn phục vụ Dashboard Quản trị viên. Áp dụng chiến lược Cache-Aside qua Redis (`platform:metrics:summary`, TTL 60 giây) để loại trừ triệt để nguy cơ thắt nút cổ chai I/O khi nhiều Admin truy cập đồng thời.
* **Response Thành công (HTTP 200 OK):**
```json
{
  "totalEnrollments": 28500,
  "totalCompletions": 9400,
  "platformCompletionRatePercent": 32.98,
  "measuredAt": "2026-09-15T09:00:00Z"
}
```

---

## 6. Giao tiếp Liên Dịch vụ & Xử lý Bất đồng bộ (Inter-service Communication) {#section-6-communication}

### 6.1. Sự kiện Xuất bản qua RabbitMQ (Published Events) {#events-published}
Dịch vụ Enrollment phát hành 3 domain events chính thức qua Exchange `lms.events`, áp dụng Message Envelope chuẩn 7 trường theo [ADR-001](../adr/ADR-001.md):

| Tên Sự Kiện Domain | Routing Key | Khi Nào Phát Ra? | Consumers Tiêu Thụ |
| :--- | :--- | :--- | :--- |
| **`ENROLLMENT_CREATED`** | `enrollment.course.created` | Học viên ghi danh thành công | • `Course Service` (tăng counter `enrolled_count`)<br>• `Notification Service` (gửi email xác nhận ghi danh) |
| **`COURSE_COMPLETED`** | `enrollment.course.completed` | Tiến độ đạt 100% thỏa mãn `BR-PROGRESS-02` | • `Notification Service` (thông báo chúc mừng hoàn thành)<br>• `Enrollment Service` (kích hoạt Worker nội bộ render PDF) |
| **`CERTIFICATE_ISSUED`** | `enrollment.certificate.issued` | Worker render xong tệp PDF lên MinIO, cập nhật `pdf_s3_key` và `pdf_status = 'READY'` | • `Notification Service` (gửi email chúc mừng kèm liên kết tải PDF an toàn 100%) |

* **Cấu trúc Envelope mẫu của `CERTIFICATE_ISSUED` (Đầy đủ file PDF MinIO):**
```json
{
  "eventId": "e9b2c3d4-1a2b-3c4d-5e6f-7a8b9c0d1e2f",
  "eventType": "CERTIFICATE_ISSUED",
  "occurredAt": "2026-09-13T09:40:02Z",
  "producer": "enrollment-service",
  "version": "1.0",
  "correlationId": "c9d8e7f6-a5b4-3c2d-1e0f-9a8b7c6d5e4f",
  "payload": {
    "certificateId": "7a8b9c0d-1e2f-3a4b-5c6d-7e8f9a0b1c2d",
    "certificateUuid": "550e8400-e29b-41d4-a716-446655440000",
    "enrollmentId": "8f3b2a1c-4d5e-6f7a-8b9c-0d1e2f3a4b5c",
    "courseId": "3fa85f64-5717-4562-b3fc-2c963f66afa6",
    "courseTitle": "Lập trình Microservices với Spring Boot & Docker",
    "studentId": "987e6543-e21b-43d2-b654-426614174111",
    "studentName": "Đinh Thị Nguyệt Thanh",
    "studentEmail": "thanh.dinh@example.com",
    "issuedAt": "2026-09-13T09:40:00Z",
    "pdfS3Key": "certificates/550e8400-e29b-41d4-a716-446655440000.pdf",
    "downloadEndpoint": "https://api.lms.com/api/v1/certificates/550e8400-e29b-41d4-a716-446655440000",
    "verificationUrl": "https://lms.com/verify/550e8400-e29b-41d4-a716-446655440000"
  }
}
```

> [!NOTE]
> **Thiết kế Bền vững cho Tệp PDF:** Payload sự kiện chứa `certificateUuid` và `pdfS3Key` thay vì lưu trữ Pre-signed URL có chữ ký bảo mật (vốn bị hết hạn sau TTL tối đa 7 ngày). Notification Service khi biên soạn email sẽ đính kèm liên kết cố định `downloadEndpoint` (hoặc `verificationUrl`); khi người dùng nhấp vào liên kết, Enrollment Service sẽ trích xuất `pdfS3Key` để sinh Pre-signed URL mới tức thời, bảo đảm người dùng luôn tải được chứng chỉ bất kỳ lúc nào.

### 6.2. Sự kiện Lắng nghe từ RabbitMQ (Subscribed Events) {#events-subscribed}
Dịch vụ Enrollment lắng nghe qua 2 hàng đợi: hàng đợi nghiệp vụ liên service `enrollment.events.queue` và hàng đợi tác vụ nền nội bộ `enrollment.certificate.render.queue` (kèm Dead-Letter Exchange `lms.events.dlx`):

| Tên Sự Kiện Lắng Nghe | Routing Key | Nguồn Phát | Xử lý Nghiệp Vụ Khi Nhận Event | Cơ Chế Idempotency |
| :--- | :--- | :--- | :--- | :--- |
| **`COURSE_UPDATED`** | `course.content.updated` | `Course Service` | Cập nhật cấu trúc bài học và quiz delta (`addedLessonIds`, `removedLessonIds`, `addedQuizIds`, `removedQuizIds`), tính lại % tiến độ toàn diện cho học viên đang học theo `BR-PROGRESS-04`. Chứng chỉ đã cấp giữ nguyên giá trị bất biến (`BR-PROGRESS-03`). | Kiểm tra `eventId` trong bảng `consumed_events` |
| **`QUIZ_SUBMITTED`** | `assessment.quiz.submitted` | `Assessment Service` | Cập nhật read-model `quiz_progress` (`bestScore`, `passed = true`). Nếu đạt và là bài cuối cùng, kích hoạt quy trình hoàn thành khóa học `BR-PROGRESS-02` và cấp chứng chỉ. | Kiểm tra `eventId` trong bảng `consumed_events` |
| **`COURSE_COMPLETED`** *(Internal Worker)* | `enrollment.course.completed` | `Enrollment Service` | Tiêu thụ bởi Certificate PDF Worker: rút thông tin học viên, render file PDF (kèm QR verify), upload lên MinIO S3, cập nhật `certificates.pdf_s3_key`, chuyển `certificates.pdf_status = 'READY'` và ghi Outbox phát hành `CERTIFICATE_ISSUED`. | Idempotent Check: Nếu `certificates.pdf_status = 'READY'` $\rightarrow$ Bỏ qua không render lại. |

### 6.3. Lời gọi Đồng bộ OpenFeign Ra Ngoài (Outbound REST Calls) {#openfeign-outbound}
Tuân thủ nguyên tắc đồ thị phụ thuộc phi chu trình (Acyclic Dependencies Principle — DAG) và [ADR-003](../adr/ADR-003.md):

| Service Được Gọi | Endpoint Được Gọi | Mục Đích Gọi | Cấu Hình Resilience4j & Fallback |
| :--- | :--- | :--- | :--- |
| **`course-service`** | `GET /internal/courses/{courseId}/structure` | Lấy danh sách chương mục, bài học và quiz để khởi tạo tiến độ khi học viên ghi danh | **Timeout:** Connect 1s, Read 2s.<br>**Retry:** Tối đa 2 lần (Exponential Backoff 200ms, 400ms).<br>**Circuit Breaker:** Ngưỡng lỗi 50%, sliding window 10.<br>**Fallback:** Trả về mã lỗi `503 Service Unavailable` (`COURSE_SERVICE_UNAVAILABLE`). |
| **`course-service`** | `GET /internal/lessons/{lessonId}/video-url` | Lấy Pre-signed URL từ MinIO sau khi thẩm định xong quyền ghi danh, trạng thái mở khóa và chiếm khóa Redis | **Timeout:** Connect 1s, Read 2s.<br>**Retry:** Tối đa 2 lần.<br>**Circuit Breaker:** Fail-Closed.<br>**Fallback:** Trả về `503 Service Unavailable`. |

> [!WARNING]
> **Tuyệt đối cấm gọi Đồng bộ sang Assessment Service:**
> Nhằm bảo vệ tính tự chủ và tránh tạo vòng lặp phụ thuộc (`Enrollment` $\leftrightarrow$ `Assessment`), Enrollment **tuyệt đối không gọi sync** sang Assessment Service để lấy điểm. Toàn bộ thông tin bài thi được đồng bộ bất đồng bộ thông qua sự kiện RabbitMQ `QUIZ_SUBMITTED` và lưu trữ cục bộ tại bảng `quiz_progress`.

---

### 6.4. Tích hợp Lưu trữ Đối tượng MinIO S3 (Object Storage Integration) {#minio-storage}
Tuân thủ nguyên tắc kiến trúc tại [ADR-007](../adr/ADR-007.md) và biểu mẫu [REF-003](TEMPLATE_SERVICE_DESIGN.md):

* **Nguyên tắc "Direct Access via Pre-signed URL":** Tuyệt đối không cho client tải luồng nhị phân tệp PDF chứng chỉ trực tiếp xuyên qua backend container để tránh cạn kiệt bộ nhớ Heap và tắc nghẽn luồng I/O mạng.
* **Phân vùng Bucket MinIO:** Sử dụng bucket riêng tư **`lms-attachments-private`** (Private Bucket, truy cập qua Pre-signed GET URL).
* **Quy trình Phát hành & Cung cấp Liên kết Tải Tệp:**
  1. *Lưu trữ Tệp PDF Bất biến (Worker Upload):* Sau khi hoàn tất kết xuất PDF chứng chỉ (chèn font chuẩn, mã QR tra cứu văn bằng và thông tin học viên), Worker nội bộ tải file trực tiếp lên MinIO bucket `lms-attachments-private` với Object Key tĩnh: `certificates/{certificateUuid}.pdf`. CSDL `enrollment_db` chỉ lưu Object Key tĩnh này vào cột `certificates.pdf_s3_key`, tuyệt đối không lưu Pre-signed URL có chữ ký bảo mật.
  2. *Cấp Pre-signed GET URL Động (On-the-fly Presigning):* Khi học viên hoặc nhà tuyển dụng gọi `GET /api/v1/certificates/{certificateUuid}`, Enrollment Service kiểm tra `pdf_status == 'READY'`, trích xuất `pdf_s3_key` và dùng MinIO Java SDK sinh Pre-signed GET URL động tức thời có thời hạn hiệu lực 15 phút gán vào trường `pdfDownloadUrl`. Cơ chế này loại bỏ hoàn toàn nguy cơ "link chết" do hết hạn chữ ký bảo mật, bảo đảm người dùng luôn tải được chứng chỉ bất kỳ lúc nào.

---

### 6.5. Đối soát Phân quyền & Phân định Mã lỗi 403 vs 503 {#error-code-audit}

Theo đối soát kiến trúc với **Sequence Diagram 3.3.4** và **Sequence Diagram 3.3.1** trong [DES-001](../DES-001.md), việc phân định rõ ràng giữa lỗi bảo mật/phân quyền (`403`) và lỗi hạ tầng dịch vụ phụ thuộc (`503`) là tiêu chí bắt buộc:

```mermaid
sequenceDiagram
    autonumber
    actor Client as Trình phát Học viên
    participant GW as API Gateway
    participant ENR as Enrollment Service
    participant Redis as Redis (Stream Session)
    participant CRS as Course Service (Downstream)

    Client->>GW: POST /api/v1/lessons/{lessonId}/playback-session (deviceId: "DevB")
    GW->>ENR: Forward request (X-User-Id: studentId)
    
    ENR->>ENR: Thẩm định quyền ghi danh & Mở khóa tuần tự trong enrollment_db
    alt Kịch bản 1: Chưa ghi danh & Không phải Free Preview
        ENR-->>GW: 403 Forbidden (code: NOT_ENROLLED)
        GW-->>Client: 403 Forbidden ("Bạn chưa ghi danh khóa học này")
    else Kịch bản 1.1: Chưa mở khóa theo tiến trình tuần tự (is_sequential = true)
        ENR-->>GW: 403 Forbidden (code: LESSON_LOCKED)
        GW-->>Client: 403 Forbidden ("Vui lòng hoàn thành các bài học trước để mở khóa")
    else Kịch bản 2: Đã ghi danh & Đã mở khóa hợp lệ
        ENR->>Redis: SET stream:session:{studentId} deviceId="DevB" EX 30
        Redis-->>ENR: OK (Chiếm khóa phiên độc quyền)
        ENR->>CRS: GET /internal/lessons/{lessonId}/video-url (OpenFeign)
        
        alt Kịch bản 2.1: Course Service sập / Timeout / Circuit Breaker OPEN
            CRS--xENR: Connection Timeout / 500 / Circuit Breaker OPEN
            ENR->>ENR: Resilience4j Fallback kích hoạt (Fail-Closed)
            ENR-->>GW: 503 Service Unavailable (code: COURSE_SERVICE_UNAVAILABLE)
            GW-->>Client: 503 Service Unavailable ("Dịch vụ nội dung video tạm thời gián đoạn, vui lòng thử lại sau")
        else Kịch bản 2.2: Course Service phản hồi thành công
            CRS-->>ENR: 200 OK (Pre-signed URL từ MinIO)
            ENR-->>GW: 200 OK (playbackUrl, lastStopPosition)
            GW-->>Client: 200 OK (Bắt đầu phát video trực tiếp từ MinIO)
        end
    end
```

| Tình Huống Xảy Ra | Lớp Xử Lý / Bắt Lỗi | HTTP Status | RFC 7807 Error Code | Bản Chất Lỗi |
| :--- | :--- | :---: | :--- | :--- |
| Học viên chưa bấm ghi danh khóa học | Tầng nghiệp vụ Enrollment (`AccessGuard`) | **`403 Forbidden`** | `NOT_ENROLLED` | **Bảo mật / Phân quyền:** Người dùng không có quyền truy cập học liệu. |
| Bài học chưa mở theo lộ trình tuần tự | Tầng thẩm định tuần tự (`SequentialGuard`) | **`403 Forbidden`** | `LESSON_LOCKED` | **Nghiệp vụ:** Chưa hoàn thành bài học trước (`is_sequential = true`). |
| Học viên cố truy cập tiến độ của người khác | Tầng phân quyền sở hữu tài nguyên | **`403 Forbidden`** | `FORBIDDEN_OPERATION` | **Bảo mật:** Vi phạm nguyên tắc sở hữu dữ liệu. |
| Học viên bị thiết bị khác chiếm quyền phát | Tầng kiểm soát Redis Mutex (`Heartbeat`) | **`409 Conflict`** | `STREAM_TAKEN_OVER` | **Xung đột nghiệp vụ:** Vi phạm quy tắc Single Active Stream `BR-STREAM-01`. |
| Mạng chập chờn khi gọi sang Course Service | OpenFeign Client / `FeignException.ServiceUnavailable` | **`503 Service Unavailable`** | `COURSE_SERVICE_UNAVAILABLE` | **Hạ tầng / Resilience:** Service downstream gặp sự cố, hệ thống tự bảo vệ Fail-Closed. |
| Circuit Breaker mở ngăn gọi Course Service | Resilience4j `CallNotPermittedException` | **`503 Service Unavailable`** | `CIRCUIT_BREAKER_OPEN` | **Hạ tầng / Ngắt mạch:** Ngăn chặn lỗi xếp tầng (Cascading Failure). |

---

## 7. Bảo mật, Bộ nhớ đệm & Khả năng Phục hồi (NFR & Resilience) {#section-7-nfr}

### 7.1. Bảo mật & Phân quyền Truy cập (Security & RBAC) {#security-rbac}
* **Xác thực Stateless JWT:** Toàn bộ request từ Gateway chuyển tiếp xuống đều mang thông tin định danh qua HTTP Headers (`X-User-Id`, `X-User-Roles`).
* **Kiểm tra Quyền Sở hữu Tài nguyên (Resource Ownership Verification):**
  * Trên các endpoint xem tiến độ hoặc nhận chứng chỉ, Service luôn kiểm tra `student_id` trong token phải trùng khớp với `student_id` của bản ghi trong CSDL:
    ```java
    if (!enrollment.getStudentId().equals(currentUserId) && !currentUserRoles.contains("ROLE_ADMIN")) {
        throw new ForbiddenOperationException("Bạn không có quyền truy cập dữ liệu học tập của học viên khác.");
    }
    ```
* **Bảo vệ Phân quyền Endpoint:**
  * `@PreAuthorize("hasRole('STUDENT')")` áp dụng cho toàn bộ các thao tác gửi nhịp tim, đồng bộ tiến độ, đánh dấu hoàn thành bài học và xem Dashboard cá nhân.
  * **Ngoại lệ Endpoint `playback-session`:** Endpoint `POST /api/v1/lessons/{lessonId}/playback-session` được cấu hình `permitAll()` tại Spring Security Filter Chain để hỗ trợ Khách vãng lai học thử Free Preview (`UC-GUEST-02`). Tầng Service thực hiện kiểm tra quyền động:
    * Nếu có `studentId` $\rightarrow$ Thẩm định bản ghi `enrollments` hợp lệ và kích hoạt Redis Mutex.
    * Nếu `studentId == null` $\rightarrow$ Chỉ cho phép phát nếu bài học được Course Service xác nhận `is_free_preview == true`, không quản lý Redis Mutex.
  * Các API `/internal/**` được cấu hình lọc trên tầng Network và Spring Security Filter chỉ chấp nhận kết nối từ dải IP nội bộ `172.20.0.0/16` của `lms-app-net`.

### 7.2. Cơ chế Phân tán Redis Single Active Stream Mutex & Bộ đệm Tiến độ {#redis-mutex-details}
Để đạt thông lượng cao, phản hồi $< 1\text{ms}$ theo [ADR-006](../adr/ADR-006.md) và bảo vệ CSDL PostgreSQL khỏi quá tải I/O:

| Key Pattern | Cấu trúc Dữ liệu | TTL | Mục Đích & Cơ Chế Sử Dụng |
| :--- | :---: | :---: | :--- |
| `stream:session:{studentId}` | String (JSON) | 30 giây | Khóa phiên phát độc quyền Single Active Stream Mutex (`BR-STREAM-01`), gia hạn định kỳ 10s qua heartbeat |
| `stream:progress:{studentId}:{lessonId}` | Hash | 2 giờ | Bộ đệm vị trí xem video (`currentPosition`, `watchedSeconds`, `lastDbFlushPosition`), hỗ trợ Debounce / Write-Behind 60s |
| `platform:metrics:summary` | String (JSON) | 60 giây | Bộ đệm số liệu phân tích tổng quan toàn sàn cho Admin Dashboard (`UC-ADM-07`), chống nghẽn I/O Database khi nhiều Admin truy cập đồng thời (áp dụng mô hình Cache-Aside) |

#### 7.2.1. Cấu trúc Khóa Phiên phát (Session Mutex)
* **Key:** `stream:session:{studentId}` (ví dụ: `stream:session:987e6543-e21b-43d2-b654-426614174111`).
* **Value (JSON String):**
  ```json
  {
    "sessionId": "a0eebc99-9c0b-4ef8-bb6d-6bb9bd380a11",
    "deviceId": "web-chrome-mac-01",
    "lessonId": "a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d",
    "startedAt": "2026-09-13T09:30:00Z"
  }
  ```
* **TTL mặc định:** `30` giây.

#### 7.2.2. Quy trình Thực thi Nhịp tim & Kiểm soát Chiếm quyền
1. **Tạo mới / Chiếm quyền:** Khi nhận request `POST /playback-session`, Service thực thi lệnh Redis nguyên tử: `SET stream:session:{studentId} <JSON_PAYLOAD> EX 30`.
2. **Duy trì nhịp tim:** Khi nhận `POST /heartbeat`, Service thực hiện `GET stream:session:{studentId}`.
   * Nếu `null` $\rightarrow$ Tự động tái tạo lại session mới với TTL 30s.
   * Nếu `cachedSession.deviceId != request.deviceId` $\rightarrow$ Ném ngoại lệ `ConcurrentStreamConflictException` trả về HTTP `409 Conflict (STREAM_TAKEN_OVER)`. Trình phát cũ lập tức dừng phát.
   * Nếu khớp `deviceId` $\rightarrow$ Gọi lệnh `EXPIRE stream:session:{studentId} 30` để gia hạn thời gian sống thêm 30s.

#### 7.2.3. Cơ chế Debounce / Write-Behind tối ưu I/O Cơ sở Dữ liệu
Để triệt tiêu tình trạng Write Amplification (tránh 1.000+ UPDATEs/giây xuống PostgreSQL khi có 10.000 học viên xem đồng thời):
* **Lưu đệm trên Redis Hash:** Mỗi nhịp tim 10s cập nhật dữ liệu tạm vào key `stream:progress:{studentId}:{lessonId}` với TTL 2 giờ gồm các trường: `currentPosition`, `duration`, `lastDbFlushPosition`, `bufferedAt`.
* **Chiến lược Flush xuống PostgreSQL:**
  1. **Định kỳ (Debounce 60s):** Chỉ thực thi câu lệnh SQL cập nhật `lesson_progress` khi $(\text{currentPositionSeconds} - \text{lastDbFlushPosition} \ge 60\text{s})$ hoặc khi thời lượng xem tích lũy vượt ngưỡng hoàn thành $\ge 90\%$.
  2. **Sự kiện Tức thì (Immediate Flush):** Khi học viên nhấn Tạm dừng (Pause), gọi `POST /api/v1/lessons/{lessonId}/complete`, hoặc rời khỏi trang (sự kiện `beforeunload` của trình duyệt).
  3. **Bảo vệ Đơn điệu (Monotonic Guard SQL):** Sử dụng hàm `GREATEST` trong câu lệnh SQL nguyên tử để đảm bảo mốc thời gian xem không bao giờ bị thụt lùi do gói tin nhịp tim đến chậm vì mạng trễ:
     ```sql
     UPDATE lesson_progress 
     SET last_position_seconds = GREATEST(last_position_seconds, :currentPosition),
         watched_seconds = watched_seconds + :deltaSeconds,
         updated_at = CURRENT_TIMESTAMP
     WHERE enrollment_id = :enrollmentId AND lesson_id = :lessonId;
     ```

#### 7.2.4. Khả năng Chịu lỗi Redis (Fail-Open Graceful Degradation Policy)
Trong kịch bản xấu nhất khi cụm Redis gặp sự cố (Down, Connection Timeout hoặc Split-brain):
* Lời gọi thao tác với Redis được bọc qua Resilience4j Circuit Breaker (`redisMutexCircuitBreaker`).
* **Chiến lược Suy giảm Êm dịu (Fail-Open):** Nếu Redis không phản hồi hoặc Circuit Breaker mở:
  1. Service ghi log cảnh báo `WARN: Redis Mutex Unavailable. Falling back to Fail-Open mode`.
  2. Tăng counter cảnh báo Prometheus `lms_redis_mutex_fallback_total`.
  3. **Không ném lỗi HTTP 500/503** mà tiếp tục gọi Course Service lấy Pre-signed URL và phản hồi thành công `200 OK` cho học viên.
  4. Trải nghiệm học tập liên tục của người dùng chân chính được ưu tiên cao hơn việc xử lý chống chia sẻ tài khoản trong giai đoạn khôi phục hạ tầng.

### 7.3. Khả năng Chịu lỗi & Từ điển Mã lỗi RFC 7807 (Problem Details per ADR-009) {#resilience-errors}

Toàn bộ các phản hồi lỗi từ Enrollment & Progress Service đều được chuẩn hóa nghiêm ngặt theo tiêu chuẩn quốc tế **RFC 7807 / RFC 9457** (`application/problem+json`) theo quyết định kiến trúc [ADR-009](../adr/ADR-009.md).

#### 7.3.1. Cơ chế Hiện thực hóa Tập trung qua Spring Framework 6 (`ProblemDetail`)
Triển khai bộ điều phối `@RestControllerAdvice` kế thừa `ResponseEntityExceptionHandler` (tận dụng hỗ trợ gốc của **Spring Framework 6 / Spring Boot 3.3.4+**):
* **Lớp nền tảng Spring 6:** Sử dụng `org.springframework.http.ProblemDetail`.
* **Trường mở rộng bắt buộc:** Sử dụng `ProblemDetail.setProperty("code", ...)` và `ProblemDetail.setProperty("timestamp", ...)` để đính kèm Business Error Code dạng `SCREAMING_SNAKE_CASE` và thời gian ISO-8601 UTC.
* **Header Giao vận:** Tự động đính kèm `Content-Type: application/problem+json` cho mọi phản hồi lỗi $4xx$ và $5xx$.
* **Bảo mật An toàn:** Tuyệt đối ẩn hoàn toàn dấu vết Stack Trace nội bộ khi phản hồi cho Client; chỉ ghi nhật ký chi tiết vào Server Log kèm `correlationId` để phục vụ truy vết sự cố.

```java
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    @ExceptionHandler(EnrollmentException.class)
    public ProblemDetail handleEnrollmentException(EnrollmentException ex, HttpServletRequest request) {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(ex.getHttpStatus(), ex.getMessage());
        problem.setType(URI.create("https://api.lms.com/errors/" + ex.getErrorCode().toLowerCase().replace('_', '-')));
        problem.setTitle(ex.getTitle());
        problem.setInstance(URI.create(request.getRequestURI()));
        // Đính kèm các trường mở rộng bắt buộc theo ADR-009:
        problem.setProperty("code", ex.getErrorCode());
        problem.setProperty("timestamp", Instant.now().toString());
        return problem;
    }
}
```

#### 7.3.2. Cấu trúc Response Lỗi Chuẩn Mực (ADR-009 / RFC 7807 / RFC 9457)
```json
{
  "type": "https://api.lms.com/errors/concurrent-stream",
  "title": "Stream Taken Over",
  "status": 409,
  "detail": "Tài khoản của bạn đang phát video trên một thiết bị khác. Phiên phát này đã bị tạm dừng.",
  "instance": "/api/v1/lessons/a1b2c3d4-e5f6-7a8b-9c0d-1e2f3a4b5c6d/heartbeat",
  "code": "STREAM_TAKEN_OVER",
  "timestamp": "2026-09-13T09:35:10Z"
}
```

#### 7.3.3. Bảng Từ điển Mã lỗi Toàn diện (Error Code Dictionary)

| Mã Lỗi Java / Enum | HTTP Status | URI Type (`ADR-009`) | Mô Tả Chi Tiết Ngữ Cảnh & Nguyên Nhân | Biện Pháp Khắc Phục Khuyến Nghị |
| :--- | :---: | :--- | :--- | :--- |
| `NOT_ENROLLED` | 403 | `https://api.lms.com/errors/not-enrolled` | Học viên chưa ghi danh khóa học và bài học không mở học thử | Điều hướng học viên đến màn hình đăng ký ghi danh khóa học (`POST /api/v1/courses/{id}/enroll`). |
| `LESSON_LOCKED` | 403 | `https://api.lms.com/errors/lesson-locked` | Bài học bị khóa do chưa hoàn thành bài học trước trong chế độ học tuần tự (`UC-STU-04`) | Hướng dẫn học viên hoàn thành các bài học trước để mở khóa bài học tiếp theo. |
| `QUIZ_LOCKED` | 403 | `https://api.lms.com/errors/quiz-locked` | Bài thi Quiz bị khóa do chưa hoàn thành bài học/quiz trước theo tiến trình tuần tự | Yêu cầu học viên hoàn thành bài học trước để đủ điều kiện mở đề thi trắc nghiệm. |
| `FORBIDDEN_OPERATION` | 403 | `https://api.lms.com/errors/forbidden` | Cố tình truy cập hoặc chỉnh sửa tiến độ của học viên khác | Kiểm tra quyền xác thực người dùng hoặc từ chối truy cập. |
| `ALREADY_ENROLLED` | 409 | `https://api.lms.com/errors/already-enrolled` | Học viên đã có bản ghi ghi danh đang hoạt động | Tự động khôi phục bản ghi tiến độ hiện tại (Idempotent Recovery). |
| `STREAM_TAKEN_OVER` | 409 | `https://api.lms.com/errors/concurrent-stream` | Tài khoản đang phát video trên thiết bị khác theo `BR-STREAM-01` | Trình phát video tạm dừng (Pause) và hiển thị thông báo phiên bị chiếm quyền. |
| `COURSE_NOT_PUBLISHED` | 400 | `https://api.lms.com/errors/course-not-published` | Khóa học chưa ở trạng thái Published, không thể ghi danh | Chờ Giảng viên hoàn thiện và Quản trị viên phê duyệt xuất bản khóa học. |
| `INVALID_SYNC_PAYLOAD` | 400 | `https://api.lms.com/errors/invalid-sync-payload` | Dữ liệu đồng bộ offline không hợp lệ hoặc vượt quá giới hạn 50 phần tử | Kiểm tra tính hợp lệ của mảng `syncItems` và mã `lessonId` gửi lên. |
| `LESSON_NOT_FOUND` | 404 | `https://api.lms.com/errors/lesson-not-found` | Không tìm thấy mã bài học trong đề cương khóa học | Làm mới lại cây đề cương khóa học từ máy chủ. |
| `CERTIFICATE_NOT_FOUND`| 404 | `https://api.lms.com/errors/certificate-not-found`| Mã chứng chỉ UUID tra cứu không tồn tại trên hệ thống | Kiểm tra lại độ chính xác của chuỗi UUID chứng chỉ trong mã QR/đường link. |
| `COURSE_INCOMPLETE` | 422 | `https://api.lms.com/errors/course-incomplete` | Chưa thỏa mãn điều kiện $100\%$ bài giảng/quiz theo `BR-PROGRESS-02` | Yêu cầu học viên hoàn thành toàn bộ các bài học và bài thi còn lại trước khi cấp chứng chỉ. |
| `COURSE_SERVICE_UNAVAILABLE`| 503 | `https://api.lms.com/errors/course-service-unavailable` | Lỗi kết nối hoặc timeout khi gọi sang Course Service | Hệ thống áp dụng Fail-Closed, đề nghị học viên thử lại sau ít phút. |
| `CIRCUIT_BREAKER_OPEN` | 503 | `https://api.lms.com/errors/circuit-breaker-open` | Circuit Breaker của Resilience4j đang mở, ngắt kết nối tạm thời | Tự động ngắt mạch chống sập dây chuyền, hệ thống tự thử lại sau 10 giây (Half-Open). |

### 7.4. Cấu hình Luồng Ảo Java 21 & An Toàn Connection Pool (Virtual Threads & HikariCP per ADR-007) {#virtual-threads-hikaricp}
Nhằm hiện thực hóa quyết định kiến trúc [ADR-007](../adr/ADR-007.md) (Java 21 Virtual Threads & Non-blocking I/O) và đảm bảo an toàn tài nguyên phần cứng dưới tải cao ($> 10.000$ concurrent requests):

#### 7.4.1. Kích hoạt Virtual Threads
Enrollment & Progress Service tận dụng hỗ trợ của Spring Boot 4.x cho Project Loom Virtual Threads:
```yaml
spring:
  threads:
    virtual:
      enabled: true
```
Mỗi HTTP request đến từ API Gateway và mỗi consumer từ RabbitMQ được xử lý trên một Virtual Thread độc lập, mang lại thông lượng I/O cao với chi phí RAM cực thấp ($\approx 1\text{KB}$ stack footprint per thread).

#### 7.4.2. Định cỡ & Kiểm soát Rò rỉ HikariCP Connection Pool
Virtual Threads có thể tạo ra hàng chục nghìn luồng đồng thời, nhưng CSDL PostgreSQL (`postgres_enroll`) chỉ tối ưu khi số lượng Physical Connections ở mức kiểm soát được. Do đó, kích thước Connection Pool được cấu hình chặt chẽ để bảo vệ PostgreSQL:
```yaml
spring:
  datasource:
    hikari:
      pool-name: EnrollmentHikariPool
      maximum-pool-size: 30
      minimum-idle: 10
      connection-timeout: 30000 # 30s timeout nếu pool cạn kiệt
      idle-timeout: 600000       # 10 phút dọn idle connection
      max-lifetime: 1800000      # 30 phút tái tạo connection mới
      leak-detection-threshold: 2000 # Cảnh báo nếu transaction giữ connection > 2s
```

#### 7.4.3. Phòng tránh Hiện tượng Ghim Luồng Ảo (Thread Pinning Prevention)
* **Tuyệt đối không dùng `synchronized` bao bọc I/O:** Sử dụng `java.util.concurrent.locks.ReentrantLock` thay thế cho từ khóa `synchronized` trong tất cả các khối mã có thao tác blocking I/O (CSDL, Redis, RabbitMQ, HTTP calls) để tránh ghim Virtual Thread vào Carrier Thread nền của JVM.
* **Tách biệt lời gọi Feign ra ngoài `@Transactional`:** Tuyệt đối không gọi OpenFeign sang Course Service bên trong block `@Transactional` để không chiếm dụng connection từ HikariCP trong lúc chờ mạng I/O phản hồi.
