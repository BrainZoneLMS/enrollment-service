package com.brainzone.enrollment.repository;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.brainzone.enrollment.entity.CourseCompletion;

@Repository
public interface CourseCompletionRepository extends JpaRepository<CourseCompletion, UUID> {
    Optional<CourseCompletion> findByEnrollmentId(UUID enrollmentId);
}
