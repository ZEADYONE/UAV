from eth_account import Account
import secrets

print("Đang đúc khóa bảo mật mới cho UAV...")

# Tạo token 32 bytes ngẫu nhiên
priv_token = secrets.token_hex(32)
private_key = "0x" + priv_token
acct = Account.from_key(private_key)

print("\n==== THÔNG TIN ĐỊNH DANH UAV MỚI ====")
print(f"🔑 PRIVATE KEY (Dán vào file uav_simulator.py):")
print(f"   {private_key}")
print("-" * 50)
print(f"🛡️ PUBLIC ADDRESS (Thêm vào bảng uav_registry trong MySQL):")
print(f"   {acct.address}")
print("=========================================\n")
print("LƯU Ý: Giữ bí mật Private Key. Chỉ copy Public Address cho máy chủ.")

# Đang đúc khóa bảo mật mới cho UAV...

# ==== THÔNG TIN ĐỊNH DANH UAV MỚI ====
# 🔑 PRIVATE KEY (Dán vào file uav_simulator.py):
#    0xe74db7c256359cb98032a91225cd0cb0f9e29d26685589091b7d59df1809e94d
# --------------------------------------------------
# 🛡️ PUBLIC ADDRESS (Thêm vào bảng uav_registry trong MySQL):
#    0xa353e3fF686D3Add4470847eB2Be98333C4d5EDf
# =========================================