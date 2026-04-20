package com.example.uav.domain;

import java.time.LocalDateTime;

import org.hibernate.annotations.CreationTimestamp;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.Data;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "uav_telemetry", uniqueConstraints = {
        @UniqueConstraint(name = "uq_drone_nonce", columnNames = { "droneId", "nonce" })
})
@Data
@NoArgsConstructor
public class TelemetryRecord {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private String droneId;
    private Double lat;
    private Double lng;
    private Double altitude;
    private Double speed;
    private Integer heading;
    private Integer battery;
    private String mode;

    private Long nonce;

    @Column(nullable = false)
    private Long timestamp;

    @Column
    private Long batchId; // FK tới AuditLog.id

    // true = đã được gom vào Merkle batch
    private Boolean batched = false;

    @CreationTimestamp
    private LocalDateTime createdAt;

    @Column(columnDefinition = "TEXT")
    private String rawPayload; // Lưu lại chuỗi JSON gốc do Python gửi lên

    @Column(length = 255)
    private String signature; // Lưu lại chữ ký ECDSA
}