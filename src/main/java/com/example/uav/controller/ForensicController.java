package com.example.uav.controller;

import java.util.List;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.uav.service.ForensicService;

import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/forensics")
@RequiredArgsConstructor
public class ForensicController {

    private final ForensicService forensicService;

    // API Quét toàn bộ hệ thống để tìm Batch lỗi
    @GetMapping("/scan-macro")
    public ResponseEntity<Map<String, Object>> scanSystem() {
        List<Map<String, Object>> corruptedBatches = forensicService.scanAllBatches();

        return ResponseEntity.ok(Map.of(
                "status", corruptedBatches.isEmpty() ? "SECURE" : "WARNING",
                "corruptedBatchCount", corruptedBatches.size(),
                "details", corruptedBatches));
    }

    // API Khám nghiệm tử thi: Tìm chính xác record bị sửa trong 1 Batch
    @GetMapping("/scan-micro/{batchId}")
    public ResponseEntity<Map<String, Object>> scanBatchDetail(@PathVariable Long batchId) {
        List<Map<String, Object>> corruptedRecords = forensicService.findTamperedRecordsInBatch(batchId);

        return ResponseEntity.ok(Map.of(
                "batchId", batchId,
                "status", corruptedRecords.isEmpty() ? "SECURE" : "TAMPERED",
                "tamperedRecordCount", corruptedRecords.size(),
                "culprits", corruptedRecords // Danh sách thủ phạm
        ));
    }
}