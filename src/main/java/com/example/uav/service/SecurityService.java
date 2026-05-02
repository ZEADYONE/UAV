package com.example.uav.service;

import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

import org.bouncycastle.util.encoders.Hex;
import org.springframework.stereotype.Service;

import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
public class SecurityService {

    private static final String AES_KEY = System.getenv("AES_KEY") != null ? System.getenv("AES_KEY")
            : "12345678901234567890123456789012";

    public String decryptAESWithAAD(String encryptedData, String aad) throws Exception {
        String[] parts = encryptedData.split(":");
        byte[] iv = Hex.decode(parts[0]);
        byte[] ciphertextWithTag = Hex.decode(parts[1]);

        SecretKeySpec keySpec = new SecretKeySpec(AES_KEY.getBytes(StandardCharsets.UTF_8), "AES");
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");

        cipher.init(Cipher.DECRYPT_MODE, keySpec, new GCMParameterSpec(128, iv));

        // Nạp AAD (Drone ID) vào để xác thực Tag
        if (aad != null && !aad.isEmpty()) {
            cipher.updateAAD(aad.getBytes(StandardCharsets.UTF_8));
        }

        return new String(cipher.doFinal(ciphertextWithTag), StandardCharsets.UTF_8);
    }

    // Verify ECDSA
    public boolean verifyStandardSignature(String rawData, String signatureB64, String publicKeyB64) {
        try {
            byte[] publicBytes = Base64.getDecoder().decode(publicKeyB64);
            X509EncodedKeySpec keySpec = new X509EncodedKeySpec(publicBytes);
            KeyFactory keyFactory = KeyFactory.getInstance("EC");
            PublicKey publicKey = keyFactory.generatePublic(keySpec);

            Signature ecdsaVerify = Signature.getInstance("SHA256withECDSA");
            ecdsaVerify.initVerify(publicKey);
            ecdsaVerify.update(rawData.getBytes(StandardCharsets.UTF_8));

            byte[] signatureBytes = Base64.getDecoder().decode(signatureB64);
            return ecdsaVerify.verify(signatureBytes);

        } catch (java.security.SignatureException | IllegalArgumentException e) {
            log.warn("[XÁC MINH] Chữ ký sai định dạng (có thể do phiên bản cũ): {}", e.getMessage());
            return false;
        } catch (Exception e) {
            log.error("Lỗi hệ thống khi xác minh chữ ký: ", e);
            return false;
        }
    }
}