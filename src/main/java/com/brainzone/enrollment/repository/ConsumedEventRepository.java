package com.brainzone.enrollment.repository;

import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.brainzone.enrollment.entity.ConsumedEvent;

@Repository
public interface ConsumedEventRepository extends JpaRepository<ConsumedEvent, UUID> {
}
