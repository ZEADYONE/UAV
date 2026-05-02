package com.example.uav.controller;

import java.util.List;
import java.util.Map;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.example.uav.domain.TelemetryRecord;
import com.example.uav.repository.TelemetryRepository;
import com.example.uav.repository.UavRegistryRepository;
import com.example.uav.service.SecurityService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

@RestController
@RequestMapping("/api/uav")
@RequiredArgsConstructor
@Slf4j
public class TelemetryController {

    private final TelemetryRepository repo;
    private final SecurityService securityService;
    private final ObjectMapper objectMapper;
    private final UavRegistryRepository registryRepo;

    @PostMapping("/telemetry")
    public ResponseEntity<?> receive(@RequestBody Map<String, String> requestBody) {
        try {
            String droneId = requestBody.get("droneId");
            String encryptedData = requestBody.get("encryptedData");

            if (droneId == null || encryptedData == null) {
                return ResponseEntity.badRequest().body("Thiếu dữ liệu!");
            }

            // BƯỚC 1: KIỂM TRA WHITELIST TRƯỚC (CHỐNG DoS)
            var registryOpt = registryRepo.findByDroneId(droneId);
            if (registryOpt.isEmpty() || !registryOpt.get().isActive()) {
                log.warn("[XÂM NHẬP] UAV {} không có trong Whitelist!", droneId);
                return ResponseEntity.status(401).body("Thiết bị từ chối truy cập!");
            }

            // Lấy Public Key của thiết bị từ Database
            String savedPublicKey = registryOpt.get().getPublicKey();

            // BƯỚC 2: GIẢI MÃ VỚI AAD = droneId
            // Nếu Hacker đổi droneId ở ngoài, hàm này sẽ ném lỗi AEADBadTagException ngay
            // lập tức
            String decryptedJson = securityService.decryptAESWithAAD(encryptedData, droneId);
            JsonNode rootNode = objectMapper.readTree(decryptedJson);

            String payloadStr = rootNode.get("payload").asText();
            String signature = rootNode.get("signature").asText();

            // BƯỚC 3: XÁC MINH CHỮ KÝ ECDSA
            if (!securityService.verifyStandardSignature(payloadStr, signature, savedPublicKey)) {
                log.warn("[SECURE] Chữ ký giả mạo từ UAV: {}", droneId);
                return ResponseEntity.status(403).body("Chữ ký giả mạo!");
            }

            // BƯỚC 4: LƯU DATABASE
            TelemetryRecord record = objectMapper.readValue(payloadStr, TelemetryRecord.class);
            record.setBatched(false);
            record.setRawPayload(payloadStr);
            record.setSignature(signature);

            // if (isReplayAttack(record)) {
            // return ResponseEntity.status(403).body("Phát hiện tấn công phát lại!");
            // }

            try {
                repo.save(record);
                log.info("[SECURE] Đã giải mã & lưu Telemetry: ID={}, Nonce={}", droneId, record.getNonce());
                return ResponseEntity.ok(Map.of("status", "success"));
            } catch (DataIntegrityViolationException e) {
                return ResponseEntity.status(403).body("Duplicate nonce detected");
            }

        } catch (Exception e) {
            log.error("Lỗi bảo mật hoặc giải mã: {}", e.getMessage());
            return ResponseEntity.badRequest().body("Gói tin không hợp lệ hoặc bị can thiệp!");
        }
    }

    @GetMapping("/telemetry")
    public ResponseEntity<List<TelemetryRecord>> getTelemetry() {
        List<TelemetryRecord> records = repo.findAllByOrderByIdDesc();
        return ResponseEntity.ok(records);
    }

    // private boolean isReplayAttack(TelemetryRecord record) {
    // // Check 1: Nonce đã tồn tại chưa (chính xác hơn)
    // if (repo.existsByDroneIdAndNonce(record.getDroneId(), record.getNonce())) {
    // return true;
    // }
    // // Check 2: Nonce phải lớn hơn nonce hiện tại
    // return repo.findFirstByDroneIdOrderByNonceDesc(record.getDroneId())
    // .map(last -> record.getNonce() <= last.getNonce())
    // .orElse(false);
    // }
}