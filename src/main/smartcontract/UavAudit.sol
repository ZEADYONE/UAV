// SPDX-License-Identifier: MIT
pragma solidity ^0.8.0;

import "@openzeppelin/contracts/utils/cryptography/MerkleProof.sol";

contract UavAudit {

    struct AuditRecord {
        bytes32 rootHash;       // Slot 1 (32 bytes)
        address submitter;      // Slot 2 (20 bytes)
        uint32 recordCount;     // Slot 2 (4 bytes) 
        uint256 batchTimestamp; // Slot 3 (32 bytes)
        uint256 blockTime;      // Slot 4 (32 bytes)
    }

    AuditRecord[] public records;

    // Đổi recordCount thành uint32
    event RootHashStored(uint256 indexed index, uint256 indexed batchTimestamp, bytes32 rootHash, uint32 recordCount, address indexed submitter);

    // Đổi _recordCount thành uint32
    function storeRootHash(uint256 _batchTimestamp, bytes32 _rootHash, uint32 _recordCount) public {
        AuditRecord memory rec = AuditRecord({
            rootHash: _rootHash,
            submitter: msg.sender,
            recordCount: _recordCount,
            batchTimestamp: _batchTimestamp,
            blockTime: block.timestamp
        });
        
        records.push(rec);
        emit RootHashStored(records.length - 1, _batchTimestamp, _rootHash, _recordCount, msg.sender);
    }

    // Đổi kiểu trả về biến thứ 5 thành uint32
    function getRecord(uint256 index) public view returns (
        uint256, bytes32, address, uint256, uint32
    ) {
        require(index < records.length, "Index out of range");
        AuditRecord memory r = records[index];
        return (r.batchTimestamp, r.rootHash, r.submitter, r.blockTime, r.recordCount);
    }

    function getRecordCount() public view returns (uint256) {
        return records.length;
    }

    function getLatestRecord() public view returns (
        uint256, bytes32, address, uint256, uint32
    ) {
        require(records.length > 0, "No records yet");
        return getRecord(records.length - 1);
    }

    function verifyTelemetryRecord(
        uint256 batchIndex, 
        bytes32[] calldata proof, 
        bytes32 leafRecordHash
    ) public view returns (bool) {
        require(batchIndex < records.length, "Invalid batch index");
        bytes32 root = records[batchIndex].rootHash;
        return MerkleProof.verify(proof, root, leafRecordHash);
    }
}