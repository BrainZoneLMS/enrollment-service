package com.brainzone.enrollment.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.brainzone.enrollment.entity.Certificate;

@Repository
public interface CertificateRepository extends JpaRepository<Certificate, UUID> {
    // Tra cứu chứng chỉ theo mã UUID công khai in trên bằng
    Optional<Certificate> findByCertificateUuid(UUID certificateUuid);

    // Tra cứu xem khóa học này học viên đã có chứng chỉ chưa
    Optional<Certificate> findByEnrollmentId(UUID enrollmentId);
}
