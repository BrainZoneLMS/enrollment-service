# BrainZone LMS — Enrollment & Progress Service

[![Java 21](https://img.shields.io/badge/Java-21%20LTS-orange.svg)](https://openjdk.org/projects/jdk/21/)
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.3.4-brightgreen.svg)](https://spring.io/projects/spring-boot)
[![Virtual Threads](https://img.shields.io/badge/Loom-Virtual%20Threads-blueviolet.svg)](https://openjdk.org/projects/loom/)
[![PostgreSQL](https://img.shields.io/badge/PostgreSQL-16-blue.svg)](https://www.postgresql.org/)
[![Redis](https://img.shields.io/badge/Redis-7-red.svg)](https://redis.io/)
[![Flyway](https://img.shields.io/badge/Flyway-Database%20Migration-red.svg)](https://flywaydb.org/)
[![Docker](https://img.shields.io/badge/Docker-Ready-2496ED.svg)](https://www.docker.com/)

---

## 1. Giới Thiệu Chung (Overview)

**Enrollment & Progress Service** là dịch vụ quản lý trung tâm về quyền ghi danh, theo dõi tiến độ học tập và cấp chứng nhận trong hệ sinh thái nền tảng **BrainZone LMS**.

Dịch vụ đóng vai trò then chốt trong việc kiểm soát quyền truy cập khóa học, đồng bộ hóa vị trí học tập đa nền tảng (Web & Mobile) theo thời gian thực, bảo vệ bản quyền nội dung thông qua cơ chế chống chia sẻ tài khoản học lậu, thẩm định điều kiện hoàn thành khóa học và phát hành giấy chứng nhận tốt nghiệp số hóa.

### Thông số dịch vụ:
- **Tên dịch vụ:** `enrollment-service`
- **Cổng dịch vụ mặc định:** `8083`
- **Cơ sở dữ liệu:** PostgreSQL (`enrollment_db`)
- **Bộ nhớ đệm & Khóa phân tán:** Redis 7 (Port `6379`)
- **Tích hợp liên dịch vụ:** Cung cấp endpoint thẩm định ghi danh nội bộ (`/internal/enrollments/check`) phục vụ các dịch vụ đồng hành như Assessment Service và Community Service.

---

## 2. Tính Năng Nổi Bật & Quy Tắc Nghiệp Vụ (Key Features & Business Logic)

### 2.1. Quản Lý Ghi Danh & Phân Quyền Truy Cập (Enrollment Access Control)
* Ghi nhận và quản lý trạng thái đăng ký khóa học của học viên (`ACTIVE`, `COMPLETED`, `EXPIRED`, ...).
* Cung cấp cơ chế xác thực nội bộ nhanh chóng để các dịch vụ khác kiểm tra học viên đã chính thức ghi danh vào khóa học hay chưa trước khi cấp quyền làm bài thi hoặc tham gia thảo luận.

### 2.2. Cơ Chế Chống Xem Đồng Thời (Single Active Stream Mutex)
* **Bảo vệ bản quyền & Công bằng:** Nhằm triệt tiêu hành vi dùng chung một tài khoản học trực tuyến trên nhiều thiết bị cùng lúc, hệ thống áp dụng cơ chế khóa phân tán **Redis Mutex Lock**.
* **Nguyên lý hoạt động:**
  - Mỗi tài khoản học viên chỉ được phép duy trì **duy nhất 01 luồng phát video** tại một thời điểm trên toàn hệ thống.
  - Khi xem bài giảng, ứng dụng gửi tín hiệu nhịp tim định kỳ (Heartbeat 10 giây) để giữ khóa `lms:stream:{studentId}` với thời gian sống (TTL) 15 giây.
  - Nếu học viên mở video trên một thiết bị thứ hai, luồng phát ở thiết bị thứ nhất sẽ bị ngắt ngay lập tức và trả về mã phản hồi xung đột **HTTP 409 Conflict**.

### 2.3. Theo Dõi Tiến Trình Học Tập Thời Gian Thực (Real-Time Progress Tracking)
* **Quy chuẩn hoàn thành bài học Video:** Học viên phải có thời lượng xem thực tế tích lũy đạt tối thiểu $\mathbf{\ge 90\%}$ tổng thời lượng bài giảng mới được hệ thống ghi nhận là hoàn thành bài học.
* **Quy chuẩn hoàn thành bài học Reading:** Tự động đánh dấu hoàn thành khi học viên cuộn hết trang tài liệu và bấm xác nhận tiếp thu.
* **Lưu điểm dừng tự động (Resume Playback):** Tự động lưu trữ mốc thời gian xem dở dang của video, cho phép học viên tiếp tục bài học một cách liền mạch trên mọi thiết bị.

### 2.4. Thẩm Định Hoàn Thành & Cấp Phát Chứng Chỉ (Course Completion & Certification)
* **Điều kiện tốt nghiệp:**
  $$\text{Hoàn thành Khóa học} \iff (100\% \text{ Bài học bắt buộc Hoàn thành}) \land (100\% \text{ Bài Quiz bắt buộc Đạt PASS})$$
* **Tính bất biến của Giấy chứng nhận:** Khi học viên đạt đủ điều kiện, hệ thống tự động sinh một mã định danh bất biến **Certificate UUID** duy nhất. Hồ sơ chứng nhận điện tử và file PDF chứng chỉ được sinh và lưu trữ tĩnh an toàn, đảm bảo tính pháp lý và không thể bị chỉnh sửa trái phép.
* **Bảo lưu kết quả khi cập nhật đề cương:** Những học viên đã nhận chứng chỉ sẽ được bảo lưu kết quả tốt nghiệp vĩnh viễn ngay cả khi giảng viên bổ sung thêm bài học mới vào khóa học sau đó.

---

## 3. Kiến Trúc Kỹ Thuật (Architecture & Tech Stack)

* **Java 21 LTS & Virtual Threads (Project Loom):** Kích hoạt cơ chế luồng ảo (`spring.threads.virtual.enabled: true`) giúp giải phóng tối đa tài nguyên máy chủ, xử lý cực kỳ mượt mà hàng loạt kết nối cập nhật tiến độ học và heartbeat xem video theo thời gian thực.
* **Spring Boot 3.3.4 & Spring Data JPA:** Quản lý tầng truy cập dữ liệu chuẩn mực, cấu trúc hóa quan hệ thực thể rõ ràng.
* **PostgreSQL 16 & Flyway Migration:** Quản trị lược đồ cơ sở dữ liệu qua các tệp bản ghi di chuyển dữ liệu (`V1__init_enrollment_schema.sql`), tự động khởi tạo và kiểm soát tính toàn vẹn cấu trúc bảng.
* **Redis 7 (Distributed Cache & Mutex):** Sử dụng `RedisTemplate` để vận hành cơ chế khóa chống chia sẻ tài khoản và lưu bộ nhớ đệm tiến trình xem video.
* **Tối Ưu HikariCP:** Thiết lập kích thước kết nối pool (`maximum-pool-size: 20`) nhằm duy trì sự ổn định tối đa cho cơ sở dữ liệu khi hệ thống xử lý đồng thời lượng lớn request.
* **Đảm Bảo Tính Nhất Quán Dữ Liệu:** Ứng dụng mô hình Transactional Outbox (`outbox_events`) và Idempotent Consumer (`consumed_events`) để sẵn sàng kết nối an toàn với Message Broker (RabbitMQ).

---

## 4. Cấu Trúc Thư Mục (Project Structure)

```text
enrollment-service/
├── .github/
│   └── workflows/
│       └── ci.yml                        # Quy trình CI tự động kiểm thử cùng Postgres & Redis
├── src/
│   ├── main/
│   │   ├── java/com/brainzone/enrollment/
│   │   │   ├── config/                   # Cấu hình Redis (RedisConfig)
│   │   │   ├── controller/               # Bộ điều khiển REST API (EnrollmentPingController, ...)
│   │   │   │   └── internal/             # Endpoint nội bộ cho Feign Client (EnrollmentInternalController)
│   │   │   ├── dto/response/             # DTO trả về kết quả
│   │   │   ├── entity/                   # Các thực thể JPA (Enrollment, LessonProgress, Certificate, ...)
│   │   │   ├── enums/                    # Các enum định danh trạng thái
│   │   │   └── EnrollmentServiceApplication.java # Điểm khởi chạy ứng dụng Spring Boot
│   │   └── resources/
│   │       ├── db/migration/             # Bản di chuyển cơ sở dữ liệu Flyway (V1__init_enrollment_schema.sql)
│   │       └── application.yml           # Tham số cấu hình dịch vụ
│   └── test/                             # Bộ kiểm thử tự động
├── Dockerfile                            # Tệp đóng gói Docker nhiều giai đoạn
├── pom.xml                               # Quản lý thư viện phụ thuộc Maven
└── README.md
```

---

## 5. Mô Hình Dữ Liệu Cốt Lõi (Core Data Model)

Dữ liệu được tổ chức chặt chẽ trong cơ sở dữ liệu `enrollment_db`:

* **`enrollments`:** Lưu trữ thông tin ghi danh khóa học của học viên cùng ngày bắt đầu và trạng thái tham gia.
* **`lesson_progress`:** Theo dõi thời gian xem thực tế, mốc dừng cuối cùng và trạng thái (`NOT_STARTED`, `IN_PROGRESS`, `COMPLETED`) của từng bài học.
* **`quiz_progress`:** Lưu vết kết quả và trạng thái vượt qua các bài thi trắc nghiệm trong khóa học.
* **`playback_sessions`:** Quản lý các phiên phát video trực tuyến, hỗ trợ kiểm tra và ngắt phiên đồng thời.
* **`course_completions`:** Bản ghi chính thức xác nhận thời điểm học viên hoàn thành toàn bộ khóa học.
* **`certificates`:** Hồ sơ chứng chỉ hoàn thành khóa học kèm mã UUID bất biến và đường dẫn chứng chỉ PDF.
* **`outbox_events` & `consumed_events`:** Phục vụ phát tán và tiếp nhận thông điệp bất đồng bộ một cách an toàn và chống trùng lặp.

---

## 6. Danh Mục API Chính (API Endpoints)

| Phương Thức | Đường Dẫn | Chức Năng | Đối Tượng Sử Dụng |
| :--- | :--- | :--- | :--- |
| `GET` | `/api/v1/enrollments/ping` | Kiểm tra tình trạng kết nối tới cả PostgreSQL và Redis | Giám sát / Khách |
| `GET` | `/internal/enrollments/check` | Endpoint nội bộ thẩm định học viên đã ghi danh vào khóa học hay chưa | Liên dịch vụ (Feign) |
| `GET` | `/actuator/health` | Kiểm tra liveness và readiness của ứng dụng | Vận hành hệ thống |
| `GET` | `/actuator/prometheus` | Xuất số liệu đo lường hiệu năng phục vụ giám sát Prometheus | Vận hành hệ thống |

Ví dụ phản hồi từ Endpoint `/api/v1/enrollments/ping`:
```json
{
  "status": "UP",
  "service": "enrollment-service",
  "port": 8083,
  "database": "CONNECTED",
  "redis": "CONNECTED",
  "timestamp": "2026-09-28T15:20:00.000Z"
}
```

---

## 7. Cấu Hình & Biến Môi Trường (Environment Variables)

Hệ thống có thể tùy biến dễ dàng qua file [application.yml](src/main/resources/application.yml) hoặc các biến môi trường:

| Tên Biến | Giá Trị Mặc Định | Mô Tả |
| :--- | :--- | :--- |
| `SERVER_PORT` | `8083` | Cổng HTTP của dịch vụ Enrollment |
| `DB_HOST` | `localhost` | Địa chỉ máy chủ PostgreSQL |
| `DB_PORT` | `5432` | Cổng kết nối PostgreSQL |
| `DB_USER` | `postgres` | Tài khoản đăng nhập PostgreSQL |
| `DB_PASSWORD` | `postgres` | Mật khẩu truy cập PostgreSQL |
| `REDIS_HOST` | `localhost` | Địa chỉ máy chủ Redis 7 |
| `REDIS_PORT` | `6379` | Cổng dịch vụ Redis 7 |

---

## 8. Hướng Dẫn Cài Đặt & Khởi Chạy (Getting Started)

### 8.1. Yêu Cầu Môi Trường
- **Java Development Kit (JDK):** Java 21 LTS trở lên.
- **Apache Maven:** 3.9+ (hoặc wrapper `mvnw`).
- **PostgreSQL:** 16+ với cơ sở dữ liệu `enrollment_db`.
- **Redis:** 7+ (mặc định lắng nghe ở port `6379`).

### 8.2. Khởi Chạy Trực Tiếp
```bash
# 1. Điều hướng vào thư mục dự án
cd D:\BrainZone\enrollment-service

# 2. Biên dịch mã nguồn
./mvnw clean compile

# 3. Khởi chạy ứng dụng
./mvnw spring-boot:run
```

Kiểm tra trạng thái kết nối Database & Redis:
```bash
curl http://localhost:8083/api/v1/enrollments/ping
```

### 8.3. Khởi Chạy Bằng Docker
Dịch vụ được thiết kế Dockerfile nhiều giai đoạn (Multi-stage build) để tối ưu kích thước image:
```bash
# 1. Xây dựng Docker Image
docker build -t brainzone/enrollment-service:latest .

# 2. Khởi chạy Container
docker run -d \
  --name enrollment-service \
  -p 8083:8083 \
  -e DB_HOST=host.docker.internal \
  -e DB_USER=postgres \
  -e DB_PASSWORD=postgres \
  -e REDIS_HOST=host.docker.internal \
  -e REDIS_PORT=6379 \
  brainzone/enrollment-service:latest
```

### 8.4. Kiểm Thử Hệ Thống (Testing)
```bash
./mvnw clean test
```

---

## 9. Tích Hợp Liên Tục (CI/CD)

Quy trình CI hoàn chỉnh được thiết lập qua GitHub Actions (`.github/workflows/ci.yml`):
- Tự động kích hoạt khi có thay đổi trên nhánh `main` và `develop`.
- Tự động khởi chạy 2 container dịch vụ thực tế trên môi trường CI:
  - `postgres:16-alpine` (khởi tạo `enrollment_db` kèm healthcheck).
  - `redis:7-alpine` (xác thực qua lệnh `redis-cli ping`).
- Chạy lệnh `./mvnw clean verify` để kiểm tra toàn diện mã nguồn, xác thực kịch bản Flyway migration và đóng gói thành công Docker image.
