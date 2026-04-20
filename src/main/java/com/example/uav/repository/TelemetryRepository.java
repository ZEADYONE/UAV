package com.example.uav.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.stereotype.Repository;

import com.example.uav.domain.TelemetryRecord;

import jakarta.persistence.LockModeType;

@Repository
public interface TelemetryRepository extends JpaRepository<TelemetryRecord, Long> {

    List<TelemetryRecord> findAllByOrderByIdDesc();

    // ❌ CŨ — không deterministic khi timestamp trùng
    // List<TelemetryRecord> findByBatchedFalseOrderByTimestampAsc();
    // List<TelemetryRecord> findByBatchIdOrderByTimestampAsc(Long batchId);

    // ✅ MỚI — thêm Id làm tiebreaker, đảm bảo thứ tự luôn nhất quán
    List<TelemetryRecord> findByBatchedFalseOrderByTimestampAscIdAsc();

    List<TelemetryRecord> findByBatchIdOrderByTimestampAscIdAsc(Long batchId);

    List<TelemetryRecord> findByBatchedTrueOrderByTimestampAsc();

    List<TelemetryRecord> findByBatchedTrueOrderByIdDesc();

    Optional<TelemetryRecord> findFirstByDroneIdOrderByNonceDesc(String droneId);

    boolean existsByDroneIdAndNonce(String droneId, Long nonce);
}