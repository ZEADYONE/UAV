package com.example.uav.repository;

import com.example.uav.domain.UavRegistry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface UavRegistryRepository extends JpaRepository<UavRegistry, Long> {
    Optional<UavRegistry> findByPublicAddress(String publicAddress);
}