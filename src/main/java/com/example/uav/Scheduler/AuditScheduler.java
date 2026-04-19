package com.example.uav.Scheduler;

import java.time.Instant;
import java.util.List;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.example.uav.domain.AuditLog;
import com.example.uav.domain.TelemetryRecord;
import com.example.uav.repository.AuditLogRepository;
import com.example.uav.repository.TelemetryRepository;
import com.example.uav.service.BlockchainService;
import com.example.uav.service.MerkleTreeService;

import jakarta.transaction.Transactional;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

// AuditScheduler.java
@Component
@RequiredArgsConstructor
@Slf4j
public class AuditScheduler {

    private final TelemetryRepository telemetryRepo;
    private final MerkleTreeService merkleService;
    private final BlockchainService blockchainService;
    private final AuditLogRepository auditLogRepo;

    // Chạy mỗi 10 giây (Temporarily disabled - blockchain issue)
    @Scheduled(fixedRateString = "${scheduler.interval}")
    @Transactional
    public void processAndAudit() {
        List<TelemetryRecord> pending = telemetryRepo.findByBatchedFalseOrderByTimestampAscIdAsc();
        if (pending.isEmpty())
            return;

        try {
            String rootHash = merkleService.computeMerkleRoot(pending);
            String timestamp = String.valueOf(Instant.now().toEpochMilli());
            String txHash = blockchainService.storeRootHash(timestamp, rootHash, pending.size());

            // BƯỚC 1: Lưu AuditLog trước để lấy ID
            AuditLog auditLog = new AuditLog();
            auditLog.setBatchTimestamp(Instant.now().toEpochMilli());
            auditLog.setRootHash(rootHash);
            auditLog.setTxHash(txHash);
            auditLog.setRecordCount(pending.size());
            auditLog.setStartRecordId(pending.get(0).getId());
            auditLog.setEndRecordId(pending.get(pending.size() - 1).getId());
            AuditLog savedLog = auditLogRepo.save(auditLog); // flush để có ID

            // BƯỚC 2: Gán batchId vào từng record
            pending.forEach(r -> {
                r.setBatched(true);
                r.setBatchId(savedLog.getId()); // ✅ Gán đúng
            });
            telemetryRepo.saveAll(pending);

            log.info("Batch {} thành công | {} records | root={}",
                    savedLog.getId(), pending.size(), rootHash);

        } catch (Exception e) {
            log.error("Lỗi batch: {}", e.getMessage(), e);
            throw new RuntimeException(e); // ✅ Rollback transaction
        }
    }
}