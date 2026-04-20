package com.example.uav.repository;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import com.example.uav.domain.AuditLog;

import java.util.List;
import java.util.Optional;

@Repository
public interface AuditLogRepository extends JpaRepository<AuditLog, Long> {

    // Lấy record mới nhất để so sánh khi check integrity
    Optional<AuditLog> findTopByOrderByIdDesc();

    // Lấy toàn bộ log cho Dashboard (sắp xếp mới nhất trước)
    List<AuditLog> findAllByOrderByIdDesc();

    Optional<AuditLog> findByRootHash(String rootHash);
}