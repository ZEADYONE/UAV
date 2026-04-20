package com.example.uav.service;

import java.time.Instant;
import java.util.List;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.example.uav.domain.AuditLog;
import com.example.uav.domain.TelemetryRecord;
import com.example.uav.repository.AuditLogRepository;
import com.example.uav.repository.TelemetryRepository;

import lombok.RequiredArgsConstructor;

@Service
@RequiredArgsConstructor
public class AuditDbService {

    private final AuditLogRepository auditLogRepo;
    private final TelemetryRepository telemetryRepo;

    // Chỉ mở Transaction ở đây, thao tác thuần túy với RAM và Disk (MySQL)
    @Transactional
    public void saveAuditAndMarkRecords(List<TelemetryRecord> pending, String rootHash, String txHash) {
        AuditLog auditLog = new AuditLog();
        auditLog.setBatchTimestamp(Instant.now().toEpochMilli());
        auditLog.setRootHash(rootHash);
        auditLog.setTxHash(txHash);
        auditLog.setRecordCount(pending.size());
        auditLog.setStartRecordId(pending.get(0).getId());
        auditLog.setEndRecordId(pending.get(pending.size() - 1).getId());

        AuditLog savedLog = auditLogRepo.save(auditLog);

        pending.forEach(r -> {
            r.setBatched(true);
            r.setBatchId(savedLog.getId());
        });
        telemetryRepo.saveAll(pending);
    }
}