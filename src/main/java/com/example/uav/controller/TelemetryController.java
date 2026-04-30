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
    public ResponseEntity<?> receive(@RequestBody String encryptedData) {
        try {
            String decryptedJson = securityService.decryptAES(encryptedData);
            JsonNode rootNode = objectMapper.readTree(decryptedJson);
            System.out.println("DAY LA TRUOC GIA MA" + encryptedData);
            System.out.println();
            System.out.println("DAY LA SAU GIAI MA" + decryptedJson);
            System.out.println();

            String payloadStr = rootNode.get("payload").asText();
            String signature = rootNode.get("signature").asText();
            String address = rootNode.get("address").asText();

            // [THÊM MỚI] 3.1 Kiểm tra Whitelist (Danh sách trắng)
            var registryOpt = registryRepo.findByPublicAddress(address);
            if (registryOpt.isEmpty() || !registryOpt.get().isActive()) {
                log.warn("[XÂM NHẬP] UAV lạ hoặc đã bị khóa cố gửi dữ liệu! Address: {}", address);
                return ResponseEntity.status(401).body("Thiết bị từ chối truy cập (Không có trong Whitelist)!");
            }

            // 3.2 Verify Signature (ECDSA)
            if (!securityService.verifySignature(payloadStr, signature, address)) {
                log.warn("[SECURE] Chữ ký không hợp lệ từ địa chỉ: {}", address);
                return ResponseEntity.status(403).body("Chữ ký giả mạo!");
            }

            TelemetryRecord record = objectMapper.readValue(payloadStr, TelemetryRecord.class);
            record.setBatched(false);

            record.setRawPayload(payloadStr);
            record.setSignature(signature);

            // 5. Kiểm tra Nonce (Chống Replay Attack)
            if (isReplayAttack(record)) {
                log.warn("[SECURE] Phát hiện tấn công phát lại! DroneID: {}, Nonce: {}", record.getDroneId(),
                        record.getNonce());
                return ResponseEntity.status(403).body("Phát hiện tấn công phát lại (Invalid Nonce)!");
            }

            // 6. Lưu vào Database
            try {
                record.setBatched(false);
                TelemetryRecord saved = repo.save(record);

                log.info("[SECURE] Đã giải mã & lưu Telemetry: ID={}, Nonce={}", saved.getDroneId(), record.getNonce());

                return ResponseEntity.ok(Map.of("status", "success", "message", "Dữ liệu an toàn đã được tiếp nhận"));
            } catch (DataIntegrityViolationException e) {
                log.warn("[REPLAY] Nonce trùng lặp bị chặn tại DB: droneId={}, nonce={}",
                        record.getDroneId(), record.getNonce());
                return ResponseEntity.status(403)
                        .body("Duplicate nonce detected");
            }

        } catch (Exception e) {
            log.error("Lỗi bảo mật hoặc giải mã: {}", e.getMessage());
            return ResponseEntity.badRequest().body("Định dạng gói tin không hợp lệ!");
        }
    }

    @GetMapping("/telemetry")
    public ResponseEntity<List<TelemetryRecord>> getTelemetry() {
        List<TelemetryRecord> records = repo.findAllByOrderByIdDesc();
        return ResponseEntity.ok(records);
    }

    private boolean isReplayAttack(TelemetryRecord record) {
        // Check 1: Nonce đã tồn tại chưa (chính xác hơn)
        if (repo.existsByDroneIdAndNonce(record.getDroneId(), record.getNonce())) {
            return true;
        }
        // Check 2: Nonce phải lớn hơn nonce hiện tại
        return repo.findFirstByDroneIdOrderByNonceDesc(record.getDroneId())
                .map(last -> record.getNonce() <= last.getNonce())
                .orElse(false);
    }
}