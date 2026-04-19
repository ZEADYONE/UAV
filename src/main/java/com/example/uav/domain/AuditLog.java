package com.example.uav.domain;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

import java.time.LocalDateTime;

@Entity
@Table(name = "audit_log")
@Data
@NoArgsConstructor
public class AuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    // Timestamp của batch (ISO-8601, do Scheduler set)
    @Column(nullable = false)
    private Long batchTimestamp;

    // Merkle Root Hash của batch đó
    @Column(nullable = false, length = 255)
    private String rootHash;

    // Transaction hash trên blockchain
    @Column(length = 66)
    private String txHash;

    // Số lượng record trong batch này
    private Integer recordCount;

    @Column
    private Long startRecordId;

    @Column
    private Long endRecordId;

    // Tự động ghi lúc insert
    @CreationTimestamp
    private LocalDateTime createdAt;

}