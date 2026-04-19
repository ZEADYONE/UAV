package com.example.uav.service;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.web3j.crypto.Hash;
import org.web3j.utils.Numeric;

import com.example.uav.domain.TelemetryRecord;

import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
public class MerkleTreeService {

    public String computeMerkleRoot(List<TelemetryRecord> records) throws Exception {
        if (records.isEmpty())
            return "";

        List<String> hashes = records.stream()
                .map(r -> {
                    String firstHash = keccak256(
                            String.format(java.util.Locale.US, "%s|%.6f|%.6f|%.2f|%d",
                                    r.getDroneId(),
                                    r.getLat(),
                                    r.getLng(),
                                    r.getAltitude(),
                                    r.getTimestamp()));
                    return keccak256Hex(firstHash.replace("0x", ""));
                })
                .collect(Collectors.toList());

        while (hashes.size() > 1) {
            List<String> nextLevel = new ArrayList<>();
            for (int i = 0; i < hashes.size(); i += 2) {
                String left = hashes.get(i);
                String right = (i + 1 < hashes.size()) ? hashes.get(i + 1) : left;

                // Sort trước khi băm ghép (Chuẩn OpenZeppelin)
                String combinedHash;
                if (left.compareTo(right) <= 0) {
                    combinedHash = keccak256Hex(
                            left.replace("0x", "") + right.replace("0x", ""));
                } else {
                    combinedHash = keccak256Hex(right.replace("0x", "") + left.replace("0x", ""));
                }
                nextLevel.add(combinedHash);
            }
            hashes = nextLevel;
        }
        return hashes.get(0);
    }

    private String keccak256(String input) {
        return Hash.sha3String(input);
    }

    private String keccak256Hex(String hexInput) {
        byte[] inputBytes = Numeric.hexStringToByteArray(hexInput);
        byte[] hashBytes = Hash.sha3(inputBytes);
        return Numeric.toHexString(hashBytes);
    }
}