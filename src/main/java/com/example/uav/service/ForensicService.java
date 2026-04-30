package com.example.uav.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;

import com.example.uav.domain.AuditLog;
import com.example.uav.domain.TelemetryRecord;
import com.example.uav.domain.UavRegistry;
import com.example.uav.repository.AuditLogRepository;
import com.example.uav.repository.TelemetryRepository;
import com.example.uav.repository.UavRegistryRepository;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@Service
@RequiredArgsConstructor
@Slf4j
public class ForensicService {

    private final AuditLogRepository auditLogRepo;
    private final TelemetryRepository telemetryRepo;
    private final MerkleTreeService merkleService;
    private final BlockchainService blockchainService;
    private final SecurityService securityService;
    private final UavRegistryRepository registryRepo;
    private final ObjectMapper objectMapper;

    // Tiêm EntityManager để xử lý triệt để vấn đề Cache của Hibernate
    @PersistenceContext
    private EntityManager entityManager;

    /**
     * 1. TẦM VĨ MÔ (MACRO SCAN): Phát hiện Batch bị lỗi bằng Merkle Tree
     */
    public List<Map<String, Object>> scanAllBatches() {
        entityManager.clear();
        List<Map<String, Object>> corruptedBatches = new ArrayList<>();
        List<AuditLog> allLogs = auditLogRepo.findAllByOrderByIdDesc();

        for (AuditLog logEntry : allLogs) {
            if (logEntry.getTxHash() == null || logEntry.getTxHash().isBlank()
                    || logEntry.getTxHash().equals("PENDING"))
                continue;

            try {
                String blockchainHash = blockchainService.getRootHashByTxHash(logEntry.getTxHash());
                List<TelemetryRecord> batchRecords = telemetryRepo
                        .findByBatchIdOrderByTimestampAscIdAsc(logEntry.getId());

                String currentMySqlHash = merkleService.computeMerkleRoot(batchRecords);

                if (!currentMySqlHash.equalsIgnoreCase(blockchainHash)
                        || batchRecords.size() != logEntry.getRecordCount()) {
                    Map<String, Object> report = new HashMap<>();
                    report.put("batchId", logEntry.getId());
                    report.put("expectedHash", blockchainHash);
                    report.put("actualHash", currentMySqlHash);
                    report.put("expectedCount", logEntry.getRecordCount());
                    report.put("actualCount", batchRecords.size());
                    report.put("issue", "DỮ LIỆU BỊ THAY ĐỔI (TAMPERED)");
                    corruptedBatches.add(report);
                }
            } catch (RuntimeException e) {
                // SỬA Ở ĐÂY: KHÔNG add vào corruptedBatches nữa
                if (e.getMessage() != null && e.getMessage().contains("chưa được mine")) {
                    // Chỉ in ra console để Dev biết hệ thống vẫn đang hoạt động bình thường
                    log.warn("[PENDING] Batch ID {} đang chờ mạng lưới Blockchain xác nhận...", logEntry.getId());
                } else {
                    log.error("Lỗi khi quét Batch ID {}: {}", logEntry.getId(), e.getMessage());
                }
            } catch (Exception e) {
                log.error("Lỗi không xác định khi quét Batch ID {}: {}", logEntry.getId(), e.getMessage());
            }
        }
        return corruptedBatches;
    }

    /**
     * 2. TẦM VI MÔ (MICRO SCAN): Truy tìm chính xác dòng bị sửa bằng ECDSA & Đối
     * chiếu Data
     */
    public List<Map<String, Object>> findTamperedRecordsInBatch(Long batchId) {
        // Ép xóa L1 Cache của JPA để luôn lấy data tươi mới
        entityManager.clear();

        List<Map<String, Object>> tamperedRecords = new ArrayList<>();
        List<TelemetryRecord> records = telemetryRepo.findByBatchIdOrderByTimestampAscIdAsc(batchId);

        Set<String> droneIds = records.stream()
                .map(TelemetryRecord::getDroneId)
                .collect(Collectors.toSet());

        Map<String, UavRegistry> registryCache = registryRepo.findAllByDroneIdIn(droneIds)
                .stream()
                .collect(Collectors.toMap(UavRegistry::getDroneId, r -> r, (existing, replacement) -> existing));

        for (TelemetryRecord record : records) {
            boolean isIntact = false;
            String issueReason = "";

            if (record.getRawPayload() == null || record.getSignature() == null) {
                issueReason = "Mất dấu vết gốc (Không có RawPayload/Signature)";
            } else {
                UavRegistry uav = registryCache.get(record.getDroneId());
                if (uav == null) {
                    issueReason = "UAV không tồn tại trong danh sách Whitelist";
                } else {
                    String expectedAddress = uav.getPublicAddress();

                    // CHỐT 1: Chữ ký có hợp lệ với dữ liệu thô không?
                    boolean isSignatureValid = securityService.verifySignature(record.getRawPayload(),
                            record.getSignature(), expectedAddress);

                    if (!isSignatureValid) {
                        issueReason = "Chữ ký giả mạo! RawPayload đã bị can thiệp.";
                    } else {
                        // CHỐT 2: Đối chiếu chéo RawPayload và CÁC CỘT QUAN TRỌNG TRONG DB
                        // CHỐT 2: Đối chiếu chéo RawPayload và CÁC CỘT QUAN TRỌNG TRONG DB
                        try {
                            TelemetryRecord originalData = objectMapper.readValue(record.getRawPayload(),
                                    TelemetryRecord.class);

                            // Dùng List để lưu chi tiết từng trường bị sửa (trước -> sau)
                            List<String> tamperedDetails = new ArrayList<>();

                            if (Double.compare(record.getLat(), originalData.getLat()) != 0) {
                                tamperedDetails.add(String.format("Lat (Gốc: %s -> DB: %s)", originalData.getLat(),
                                        record.getLat()));
                            }
                            if (Double.compare(record.getLng(), originalData.getLng()) != 0) {
                                tamperedDetails.add(String.format("Lng (Gốc: %s -> DB: %s)", originalData.getLng(),
                                        record.getLng()));
                            }
                            if (record.getAltitude() != null && originalData.getAltitude() != null
                                    && Double.compare(record.getAltitude(), originalData.getAltitude()) != 0) {
                                tamperedDetails.add(String.format("Altitude (Gốc: %s -> DB: %s)",
                                        originalData.getAltitude(), record.getAltitude()));
                            }
                            if (record.getSpeed() != null && originalData.getSpeed() != null
                                    && Double.compare(record.getSpeed(), originalData.getSpeed()) != 0) {
                                tamperedDetails.add(String.format("Speed (Gốc: %s -> DB: %s)", originalData.getSpeed(),
                                        record.getSpeed()));
                            }
                            if (record.getDroneId() != null && !record.getDroneId().equals(originalData.getDroneId())) {
                                tamperedDetails.add(String.format("DroneId (Gốc: %s -> DB: %s)",
                                        originalData.getDroneId(), record.getDroneId()));
                            }
                            if (record.getTimestamp() != null
                                    && !record.getTimestamp().equals(originalData.getTimestamp())) {
                                tamperedDetails.add(String.format("Timestamp (Gốc: %s -> DB: %s)",
                                        originalData.getTimestamp(), record.getTimestamp()));
                            }

                            if (!tamperedDetails.isEmpty()) {
                                isIntact = false;
                                // Nối tất cả các thông báo lỗi lại với nhau
                                issueReason = "Dữ liệu bị can thiệp: " + String.join(", ", tamperedDetails);
                            } else {
                                isIntact = true; // Nguyên vẹn thực sự
                            }
                        } catch (Exception e) {
                            isIntact = false;
                            issueReason = "Không thể đọc dữ liệu RawPayload để đối chiếu!";
                        }
                    }
                }
            }

            if (!isIntact) {
                Map<String, Object> recordReport = new HashMap<>();
                recordReport.put("recordId", record.getId());
                recordReport.put("droneId", record.getDroneId());
                recordReport.put("issue", issueReason);
                tamperedRecords.add(recordReport);
            }
        }

        return tamperedRecords;
    }
}