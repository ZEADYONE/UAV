package com.example.uav.service;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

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

    // THÊM: Inject ObjectMapper để đọc lại file JSON gốc
    private final ObjectMapper objectMapper;

    /**
     * 1. TẦM VĨ MÔ (MACRO SCAN): Phát hiện Batch bị lỗi bằng Merkle Tree
     */
    public List<Map<String, Object>> scanAllBatches() {
        List<Map<String, Object>> corruptedBatches = new ArrayList<>();
        List<AuditLog> allLogs = auditLogRepo.findAllByOrderByIdDesc();

        for (AuditLog logEntry : allLogs) {
            if (logEntry.getTxHash() == null || logEntry.getTxHash().isBlank())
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
            } catch (Exception e) {
                log.error("Lỗi khi quét Batch ID {}: {}", logEntry.getId(), e.getMessage());
            }
        }
        return corruptedBatches;
    }

    /**
     * 2. TẦM VI MÔ (MICRO SCAN): Truy tìm chính xác dòng bị sửa bằng ECDSA & Đối
     * chiếu Data
     */
    public List<Map<String, Object>> findTamperedRecordsInBatch(Long batchId) {
        List<Map<String, Object>> tamperedRecords = new ArrayList<>();
        List<TelemetryRecord> records = telemetryRepo.findByBatchIdOrderByTimestampAscIdAsc(batchId);

        // 1. Lấy tất cả droneId unique trong batch này
        Set<String> droneIds = records.stream()
                .map(TelemetryRecord::getDroneId)
                .collect(Collectors.toSet());

        // 2. Load toàn bộ registry một lần duy nhất → Map để tra cứu O(1)
        Map<String, UavRegistry> registryCache = registryRepo.findAllByDroneIdIn(droneIds)
                .stream()
                .collect(Collectors.toMap(UavRegistry::getDroneId, r -> r));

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
                        // CHỐT 2: (QUAN TRỌNG) Chữ ký đúng, nhưng các cột trong Database có bị ai lén
                        // sửa không?
                        try {
                            // Dùng Jackson đọc lại dữ liệu từ chuỗi JSON gốc
                            TelemetryRecord originalData = objectMapper.readValue(record.getRawPayload(),
                                    TelemetryRecord.class);

                            // Đối chiếu Tọa độ
                            if (Double.compare(record.getLat(), originalData.getLat()) != 0 ||
                                    Double.compare(record.getLng(), originalData.getLng()) != 0) {
                                isIntact = false;
                                // ĐÚNG — Nhóm theo từng cặp (DB_lat, DB_lng) rồi (orig_lat, orig_lng)
                                issueReason = String.format(
                                        "Tọa độ DB (%s, %s) bị sửa lệch so với chữ ký gốc (%s, %s)!",
                                        record.getLat(), record.getLng(), originalData.getLat(), originalData.getLng());
                            }
                            // Bạn có thể mở rộng kiểm tra Altitude, Speed ở đây nếu cần
                            else {
                                isIntact = true; // Vượt qua cả 2 chốt an toàn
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