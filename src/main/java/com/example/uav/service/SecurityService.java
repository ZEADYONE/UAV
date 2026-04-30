package com.example.uav.service;

import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.bouncycastle.util.encoders.Hex;
import org.springframework.stereotype.Service;
import org.web3j.crypto.Hash;
import org.web3j.crypto.Keys;
import org.web3j.crypto.Sign;
import org.web3j.utils.Numeric;
import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
public class SecurityService {

    private static final String AES_KEY = System.getenv("AES_KEY") != null ? System.getenv("AES_KEY")
            : "12345678901234567890123456789012";

    public String decryptAES(String encryptedData) throws Exception {
        String[] parts = encryptedData.split(":");
        byte[] iv = Hex.decode(parts[0]);
        // Mảng byte này đang chứa cả Ciphertext và Tag (do Python nối vào)
        byte[] ciphertextWithTag = Hex.decode(parts[1]);

        SecretKeySpec keySpec = new SecretKeySpec(AES_KEY.getBytes(StandardCharsets.UTF_8), "AES");

        // Đổi sang chế độ GCM và không dùng Padding
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");

        // Cấu hình GCM với độ dài Tag là 128 bit và truyền vào IV (12 bytes)
        GCMParameterSpec gcmSpec = new GCMParameterSpec(128, iv);
        cipher.init(Cipher.DECRYPT_MODE, keySpec, gcmSpec);

        // Java sẽ tự động bóc tách Tag ở cuối mảng byte ra để xác thực toàn vẹn
        return new String(cipher.doFinal(ciphertextWithTag), StandardCharsets.UTF_8);
    }

    public boolean verifySignature(String rawData, String signatureHex, String address) {
        try {
            // 1. Chuyển Signature Hex sang mảng byte
            byte[] signatureBytes = Numeric.hexStringToByteArray(signatureHex);

            // 2. Tách R, S, V (Chuẩn Ethereum v thường là 27 hoặc 28)
            byte v = signatureBytes[64];
            if (v < 27)
                v += 27;

            Sign.SignatureData sigData = new Sign.SignatureData(
                    v,
                    Arrays.copyOfRange(signatureBytes, 0, 32),
                    Arrays.copyOfRange(signatureBytes, 32, 64));

            // 3. DÙNG HÀM NÀY ĐỂ TRÁNH DOUBLE HASH:
            // signedPrefixedMessageToKey sẽ tự thêm "\u0019Ethereum Signed Message:\n" +
            // len
            // và tự băm sha3 đúng 1 lần duy nhất.
            byte[] messageBytes = rawData.getBytes(StandardCharsets.UTF_8);
            BigInteger publicKey = Sign.signedPrefixedMessageToKey(messageBytes, sigData);

            String recoveredAddress = "0x" + Keys.getAddress(publicKey);

            log.info("[ECDSA] Đang kiểm tra...");
            log.info(" - Dữ liệu nhận được: {}", rawData);
            log.info(" - Ví phục hồi: {}", recoveredAddress);
            log.info(" - Ví mong đợi: {}", address);

            return recoveredAddress.equalsIgnoreCase(address);

        } catch (Exception e) {
            log.error("Lỗi xác minh chữ ký: ", e);
            return false;
        }
    }
}