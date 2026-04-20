package com.example.uav.controller;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.example.uav.domain.AuditLog;
import com.example.uav.domain.TelemetryRecord;
import com.example.uav.repository.AuditLogRepository;
import com.example.uav.repository.TelemetryRepository;
import com.example.uav.service.BlockchainService;
import com.example.uav.service.MerkleTreeService;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/audit")
@RequiredArgsConstructor
public class DashboardController {

        private final TelemetryRepository telemetryRepo;
        private final AuditLogRepository auditLogRepository;
        private final MerkleTreeService merkleService;
        private final BlockchainService blockchainService;

        // Lấy audit logs
        @GetMapping("/logs")
        public List<AuditLog> getAuditLogs() {
                return auditLogRepository.findAllByOrderByIdDesc();
        }

        // Kiểm tra toàn vẹn: Tính lại Merkle Root cho batch mới nhất
        @GetMapping("/check-integrity")
        public Map<String, Object> checkIntegrity() throws Exception {
                // 1. Lấy dữ liệu thật từ mạng lưới Blockchain (Gốc)
                Map<String, String> blockchainData = blockchainService.getLatestRecord();
                String blockchainHash = blockchainData.get("rootHash");
                int expectedRecordCount = Integer.parseInt(blockchainData.get("recordCount"));

                // 2. Truy vấn ngược Database xem bản ghi nào khớp với Blockchain
                Optional<AuditLog> logOpt = auditLogRepository.findByRootHash(blockchainHash);
                if (logOpt.isEmpty()) {
                        return Map.of("status", "SYNC_ERROR", "message",
                                        "Blockchain có bản ghi mới nhưng DB không tìm thấy (lỗi đồng bộ).");
                }
                AuditLog targetLog = logOpt.get();

                // 3. Lấy dữ liệu Telemetry của đúng batch đó
                List<TelemetryRecord> targetBatch = telemetryRepo
                                .findByBatchIdOrderByTimestampAscIdAsc(targetLog.getId());

                // 4. Validate đếm số lượng (Chống xóa/thêm lậu data)
                if (targetBatch.size() != expectedRecordCount) {
                        return Map.of(
                                        "status", "TAMPERED",
                                        "message", "Số lượng bản ghi bị thay đổi!",
                                        "expected", expectedRecordCount,
                                        "actual", targetBatch.size());
                }

                // 5. Tính toán Merkle Root
                String recomputedHash = merkleService.computeMerkleRoot(targetBatch);
                boolean isIntact = recomputedHash.equalsIgnoreCase(blockchainHash);

                return Map.of(
                                "batchId", targetLog.getId(),
                                "mysqlHash", recomputedHash,
                                "blockchainHash", blockchainHash,
                                "isIntact", isIntact,
                                "status", isIntact ? "OK" : "TAMPERED");
        }

        // ✅ THÊM API verify batch tùy ý
        @GetMapping("/check-integrity/{batchId}")
        public Map<String, Object> checkIntegrityByBatch(@PathVariable Long batchId) throws Exception {
                AuditLog log = auditLogRepository.findById(batchId)
                                .orElseThrow(() -> new RuntimeException("Batch not found: " + batchId));

                List<TelemetryRecord> batch = telemetryRepo.findByBatchIdOrderByTimestampAscIdAsc(batchId);

                // ✅ Tính lại Merkle Root từ dữ liệu MySQL
                String recomputedHash = merkleService.computeMerkleRoot(batch);

                // ✅ Lấy hash THẬT từ blockchain theo txHash, KHÔNG dùng log.getRootHash()
                String blockchainHash = blockchainService.getRootHashByTxHash(log.getTxHash());

                boolean isIntact = recomputedHash.equalsIgnoreCase(blockchainHash);

                return Map.of(
                                "batchId", batchId,
                                "mysqlHash", recomputedHash,
                                "blockchainHash", blockchainHash,
                                "isIntact", isIntact,
                                "status", isIntact ? "OK" : "TAMPERED",
                                "recordCount", batch.size(),
                                "txHash", log.getTxHash());
        }

        // API mô phỏng tấn công: sửa lat/lng của record
        @PostMapping("/simulate-attack/{id}")
        public Map<String, String> simulateAttack(@PathVariable Long id,
                        @RequestParam Double newLat,
                        @RequestParam Double newLng) {

                TelemetryRecord record = telemetryRepo.findById(id)
                                .orElseThrow(() -> new RuntimeException("Record not found"));
                String oldLat = String.valueOf(record.getLat());

                record.setLat(newLat);
                record.setLng(newLng);
                telemetryRepo.save(record);

                return Map.of(
                                "message", "Đã sửa MySQL thành công (mô phỏng tấn công)",
                                "oldLat", oldLat,
                                "newLat", String.valueOf(newLat));
        }
}