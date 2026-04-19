package com.example.uav.service;

import java.math.BigInteger;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.web3j.abi.FunctionEncoder;
import org.web3j.abi.FunctionReturnDecoder;
import org.web3j.abi.TypeReference;
import org.web3j.abi.datatypes.Address;
import org.web3j.abi.datatypes.Function;
import org.web3j.abi.datatypes.Type;
import org.web3j.abi.datatypes.generated.Bytes32;
import org.web3j.abi.datatypes.generated.Uint256;
import org.web3j.crypto.Credentials;
import org.web3j.protocol.Web3j;
import org.web3j.protocol.core.DefaultBlockParameterName;
import org.web3j.protocol.core.methods.request.Transaction;
import org.web3j.protocol.core.methods.response.EthCall;
import org.web3j.protocol.core.methods.response.EthGetTransactionReceipt;
import org.web3j.protocol.core.methods.response.EthSendTransaction;
import org.web3j.protocol.core.methods.response.Log;
import org.web3j.protocol.core.methods.response.TransactionReceipt;
import org.web3j.protocol.http.HttpService;
import org.web3j.tx.RawTransactionManager;
import org.web3j.utils.Numeric;

import lombok.extern.slf4j.Slf4j;

@Service
@Slf4j
public class BlockchainService {

        private final Web3j web3j;
        private final Credentials credentials;
        private final String contractAddress;
        private final long chainId;
        private final RawTransactionManager txManager;

        public BlockchainService(
                        @Value("${blockchain.rpc-url}") String rpcUrl,
                        @Value("${blockchain.private-key}") String privateKey,
                        @Value("${blockchain.contract-address}") String contractAddress,
                        @Value("${blockchain.chain-id}") long chainId) {

                this.web3j = Web3j.build(new HttpService(rpcUrl));
                this.credentials = Credentials.create(privateKey);
                this.contractAddress = contractAddress;
                this.chainId = chainId;
                this.txManager = new RawTransactionManager(this.web3j, this.credentials, this.chainId);

                log.info("Kết nối blockchain tại: {}", rpcUrl);
                log.info("Ví submitter (Backend): {}", this.credentials.getAddress());
                log.info("Chain ID đang sử dụng: {}", chainId);
        }

        public String storeRootHash(
                        String timestamp, String rootHash, int recordCount) throws Exception {
                BigInteger timestampBigInt = new BigInteger(timestamp);
                byte[] rootHashBytes = Numeric.hexStringToByteArray(rootHash);

                // ✅ Thêm Uint256 thứ 3 cho recordCount
                Function function = new Function(
                                "storeRootHash",
                                Arrays.asList(
                                                new Uint256(timestampBigInt),
                                                new Bytes32(rootHashBytes),
                                                new Uint256(BigInteger.valueOf(recordCount)) // ✅
                                ),
                                Collections.emptyList());
                String encodedFunction = FunctionEncoder.encode(function);

                // 3. Xử lý phí Gas EIP-1559
                BigInteger currentGasPrice = web3j.ethGasPrice().send().getGasPrice();
                BigInteger maxPriorityFeePerGas = BigInteger.valueOf(2_500_000_000L); // 2.5 Gwei
                BigInteger maxFeePerGas = currentGasPrice.multiply(BigInteger.valueOf(2)).add(maxPriorityFeePerGas);

                log.info("Đang gửi giao dịch... CurrentGas: {}, Tip: {}, MaxFee: {}",
                                currentGasPrice, maxPriorityFeePerGas, maxFeePerGas);

                // 4. Gửi giao dịch
                EthSendTransaction response = txManager.sendEIP1559Transaction(
                                this.chainId,
                                maxPriorityFeePerGas,
                                maxFeePerGas,
                                BigInteger.valueOf(300_000), // Gas Limit
                                this.contractAddress,
                                encodedFunction,
                                BigInteger.ZERO);

                if (response.hasError()) {
                        throw new RuntimeException("Blockchain error: " + response.getError().getMessage());
                }

                String txHash = response.getTransactionHash();
                log.info("[ĐỒNG THUẬN] Đã đẩy lên mạng lưới | txHash={} | rootHash={}", txHash, rootHash);
                return txHash;
        }

        public Map<String, String> getLatestRecord() throws Exception {
                Function function = new Function("getLatestRecord",
                                Collections.emptyList(),
                                Arrays.asList(
                                                new TypeReference<Uint256>() {
                                                }, // 0: batchTimestamp
                                                new TypeReference<Bytes32>() {
                                                }, // 1: rootHash
                                                new TypeReference<Address>() {
                                                }, // 2: submitter
                                                new TypeReference<Uint256>() {
                                                }, // 3: blockTime
                                                new TypeReference<Uint256>() {
                                                } // 4: recordCount (MỚI)
                                ));
                String encodedFunction = FunctionEncoder.encode(function);

                EthCall response = web3j.ethCall(
                                Transaction.createEthCallTransaction(credentials.getAddress(), contractAddress,
                                                encodedFunction),
                                DefaultBlockParameterName.LATEST).send();

                List<Type> decoded = FunctionReturnDecoder.decode(response.getValue(), function.getOutputParameters());

                byte[] hashBytes = (byte[]) decoded.get(1).getValue();
                String rootHashStr = Numeric.toHexString(hashBytes);

                return Map.of(
                                "timestamp", decoded.get(0).getValue().toString(),
                                "rootHash", rootHashStr,
                                "submitter", decoded.get(2).getValue().toString(),
                                "recordCount", decoded.get(4).getValue().toString() // Parse thêm recordCount
                );
        }

        // Đọc receipt → lấy event log → decode rootHash
        /**
         * ✅ BUG FIX: Layout của event data (non-indexed fields):
         *
         * Event: RootHashStored(
         * uint256 indexed index, → topics[1]
         * uint256 indexed batchTimestamp, → topics[2]
         * bytes32 rootHash, → data[0..31] ← substring(2, 66)
         * uint256 recordCount, → data[32..63] ← substring(66, 130)
         * address indexed submitter → topics[3]
         * )
         *
         * Code cũ: data.substring(66, 130) → trả về recordCount (SAI!)
         * Code mới: data.substring(2, 66) → trả về rootHash (ĐÚNG)
         */
        public String getRootHashByTxHash(String txHash) throws Exception {
                EthGetTransactionReceipt receiptResponse = web3j
                                .ethGetTransactionReceipt(txHash).send();

                TransactionReceipt receipt = receiptResponse.getTransactionReceipt()
                                .orElseThrow(() -> new RuntimeException(
                                                "Transaction không tìm thấy trên blockchain: " + txHash));

                List<Log> logs = receipt.getLogs();
                if (logs == null || logs.isEmpty()) {
                        throw new RuntimeException("Transaction receipt không có event log: " + txHash);
                }

                // Lấy event log đầu tiên (chính là RootHashStored)
                String data = logs.get(0).getData();

                // data bắt đầu bằng "0x", sau đó:
                // chars 2..65 (64 hex chars = 32 bytes) → rootHash (bytes32) ← ĐÚNG
                // chars 66..129 (64 hex chars = 32 bytes) → recordCount (uint256)
                if (data == null || data.length() < 130) {
                        throw new RuntimeException("Event data không đủ độ dài: " + data);
                }

                String rootHash = "0x" + data.substring(2, 66);
                log.info("[BLOCKCHAIN] Đọc rootHash từ txHash={}: {}", txHash, rootHash);
                return rootHash;
        }
}