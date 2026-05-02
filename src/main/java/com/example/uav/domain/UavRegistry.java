package com.example.uav.domain;

import jakarta.persistence.*;
import lombok.Data;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "uav_registry")
@Data
@NoArgsConstructor
public class UavRegistry {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(unique = true, nullable = false)
    private String droneId;

    @Column(unique = true, nullable = false)
    private String publicAddress;

    private boolean isActive = true;

    public String getPublicKey() {
        return publicAddress;
    }
}