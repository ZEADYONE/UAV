package com.example.uav.Scheduler;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import com.example.uav.domain.TelemetryRecord;
import com.example.uav.repository.TelemetryRepository;
import com.example.uav.service.AuditDbService;
import com.example.uav.service.BlockchainService;
import com.example.uav.service.MerkleTreeService;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Component
@RequiredArgsConstructor
@Slf4j
public class AuditScheduler {

    private final TelemetryRepository telemetryRepo;
    private final MerkleTreeService merkleService;
    private final BlockchainService blockchainService;
    private final AuditDbService auditDbService; // Inject Service mới

    @Scheduled(fixedDelayString = "${scheduler.interval}")
    public void processAndAudit() {
        List<TelemetryRecord> pending = telemetryRepo.findByBatchedFalseOrderByTimestampAscIdAsc();
        if (pending.isEmpty())
            return;

        String rootHash;
        try {
            rootHash = merkleService.computeMerkleRoot(pending);
        } catch (Exception e) {
            log.error("Lỗi tính Merkle Root", e);
            return;
        }

        // 1. GỌI BLOCKCHAIN (Tuyệt đối không có @Transactional ở hàm này)
        String txHash;
        try {
            String timestamp = String.valueOf(Instant.now().toEpochMilli());
            txHash = blockchainService.storeRootHash(timestamp, rootHash, pending.size());
        } catch (Exception e) {
            log.error("Lỗi gọi Blockchain, hủy batch lần này (Sẽ thử lại ở chu kỳ sau): ", e);
            return;
        }

        // 2. CẬP NHẬT DATABASE
        try {
            auditDbService.saveAuditAndMarkRecords(pending, rootHash, txHash);
            log.info("Batch thành công | {} records | root={} | txHash={}", pending.size(), rootHash, txHash);
        } catch (Exception e) {
            log.error("Lỗi cập nhật DB sau khi đã gửi lên Blockchain: ", e);
        }
    }
}