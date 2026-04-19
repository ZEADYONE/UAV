package com.example.uav.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.web3j.crypto.Credentials;
import org.web3j.protocol.Web3j;
import org.web3j.protocol.http.HttpService;

@Configuration
public class Web3jConfig {

    @Value("${blockchain.rpc-url}")
    private String rpcUrl;

    @Bean
    public Web3j web3j() {
        // Kết nối đến Node Blockchain (Geth, Infura, QuickNode...)
        return Web3j.build(new HttpService(rpcUrl));
    }

    @Bean
    public Credentials credentials(@Value("${blockchain.private-key}") String privateKey) {
        // Quản lý ví từ Private Key để ký giao dịch
        return Credentials.create(privateKey);
    }
}
