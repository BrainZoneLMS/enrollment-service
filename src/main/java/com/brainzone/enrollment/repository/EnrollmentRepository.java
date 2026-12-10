package com.brainzone.enrollment.repository;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.brainzone.enrollment.entity.Enrollment;
import com.brainzone.enrollment.enums.EnrollmentStatus;

@Repository
public interface EnrollmentRepository extends JpaRepository<Enrollment, UUID> {
    //Tìm xem học viên đã ghi danh khóa này chưa
    Optional<Enrollment> findByStudentIdAndCourseId(UUID studentId, UUID courseId);

    //Kiểm tra nhanh xem học viên có đang học khóa này không
    boolean existsByStudentIdAndCourseIdAndStatus(UUID studentId, UUID courseId, EnrollmentStatus status);

    //Lấy danh sách khóa học mà 1 học viên đã ghi danh (có phân trang)
    Page<Enrollment> findByStudentId(UUID studentId, Pageable pageable);

    // Lấy danh sách khóa học của học viên có lọc theo trạng thái kèm phân trang
    Page<Enrollment> findByStudentIdAndStatus(UUID studentId, EnrollmentStatus status, Pageable pageable);

    // Đếm tổng số học viên ghi danh vào khóa học
    long countByCourseId(UUID courseId);

    // Đếm số học viên theo trạng thái
    long countByCourseIdAndStatus(UUID courseId, EnrollmentStatus status);

    // Tính điểm tiến độ phần trăm trung bình của tất cả học viên trong khóa học
    @Query("SELECT AVG(e.progressPercent) FROM Enrollment e WHERE e.courseId = :courseId")
    BigDecimal getAverageProgressPercent(@Param("courseId") UUID courseId);
    
    // Đếm tổng số lượt hoàn thành toàn sàn (status = COMPLETED)
    long countByStatus(EnrollmentStatus status);

    // Lấy danh sách học viên theo trạng thái trong khóa học (dùng cho đồng bộ COURSE_UPDATED chỉ với ACTIVE)
    List<Enrollment> findByCourseIdAndStatus(UUID courseId, EnrollmentStatus status);
}