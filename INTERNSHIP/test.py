import collections
import collections.abc
# Fix lỗi tương thích cho dronekit trên Python 3.10+
collections.MutableMapping = collections.abc.MutableMapping

from dronekit import connect
import time
import requests
import json
import os

# Thư viện mã hóa
from cryptography.hazmat.primitives import padding
from cryptography.hazmat.primitives.ciphers import Cipher, algorithms, modes

# Ethereum signing
from eth_account import Account
from eth_account.messages import encode_defunct

# ================== CONFIG (CHUẨN DOANH NGHIỆP) ==================
# Đọc từ biến môi trường để bảo mật, nếu không có thì dùng giá trị mặc định (để test)
SPRING_BOOT_URL = os.environ.get("SPRING_BOOT_URL", "http://localhost:8080/api/uav/telemetry")
# DRONE_ID = os.environ.get("DRONE_ID", "UAV-001")
DRONE_ID = "UAV-001"

# 🔑 Private key CỦA RIÊNG UAV (Không dùng Ganache nữa)
# Bạn chạy script generate_key ở dưới để lấy mã điền vào đây, hoặc truyền qua biến môi trường
# PRIVATE_KEY = os.environ.get("UAV_PRIVATE_KEY", "0x_ĐIỀN_PRIVATE_KEY_MỚI_CỦA_UAV_VÀO_ĐÂY")
PRIVATE_KEY = "0xe74db7c256359cb98032a91225cd0cb0f9e29d26685589091b7d59df1809e94d"

try:
    acct = Account.from_key(PRIVATE_KEY)
    WALLET_ADDRESS = acct.address
except ValueError:
    print("[LỖI] Private Key không hợp lệ! Vui lòng tạo khóa mới và cập nhật cấu hình.")
    exit()

# 🔐 AES-256 key (Phải đúng 32 bytes - khớp với Spring Boot)
AES_KEY = os.environ.get("AES_KEY", "12345678901234567890123456789012").encode()

# ================== FUNCTIONS ==================

def encrypt_aes_gcm(plaintext: str):
    """
    Mã hóa AES-256 GCM (Không cần Padding).
    Khớp với Cipher.getInstance("AES/GCM/NoPadding") bên Java.
    """
    # Khuyến nghị dùng IV 12 bytes cho GCM
    iv = os.urandom(12) 
    
    cipher = Cipher(algorithms.AES(AES_KEY), modes.GCM(iv))
    encryptor = cipher.encryptor()
    
    # GCM là stream cipher nên không cần padding
    ciphertext = encryptor.update(plaintext.encode()) + encryptor.finalize()
    
    # Lấy Auth Tag (16 bytes mặc định) do GCM sinh ra
    tag = encryptor.tag
    
    # Gộp iv và (ciphertext + tag) để Java giải mã nguyên khối
    return iv.hex() + ":" + (ciphertext + tag).hex()

def sign_payload(data_string: str):
    """Ký theo chuẩn Ethereum (ECDSA secp256k1)"""
    message = encode_defunct(text=data_string)
    signed_message = Account.sign_message(message, PRIVATE_KEY)
    return signed_message.signature.hex()

# ================== MAIN PROCESS ==================

print("=========================================")
print("🚀 KHỞI ĐỘNG UAV SECURE TELEMETRY 🚀")
print(f"📡 Drone ID: {DRONE_ID}")
print(f"🛡️ Định danh ví (Public Address): {WALLET_ADDRESS}")
print("=========================================")

try:
    print("Đang kết nối SITL Drone...")
    # Dùng SITL hoặc port thực tế của bạn
    vehicle = connect('udp:0.0.0.0:14550', wait_ready=True, timeout=30)
    print("[OK] Đã kết nối Drone thành công!")
except Exception as e:
    print(f"[LỖI] Không thể kết nối Drone: {e}")
    exit()

nonce_counter = int(time.time_ns())  # Dùng timestamp nanosecond làm nonce khởi đầu, đảm bảo tăng dần và duy nhất qua mỗi lần gửi

try:
    while True:
        nonce_counter += 1
        loc = vehicle.location.global_relative_frame

        if loc.lat is None or loc.lon is None:
            print("[WAIT] Chưa có GPS fix... Đang chờ tín hiệu vệ tinh.")
            time.sleep(2)
            continue

        telemetry_data = {
            "heading": vehicle.heading if vehicle.heading else 0,  # ✅
    "mode": str(vehicle.mode.name) if vehicle.mode else "UNKNOWN",  # ✅
            "droneId": DRONE_ID,
            "lat": round(loc.lat, 7),
            "lng": round(loc.lon, 7),
            "altitude": round(loc.alt, 2),
            "speed": round(vehicle.groundspeed, 2),
            "battery": vehicle.battery.level if vehicle.battery else 0,
            "nonce": nonce_counter,
            "timestamp": int(time.time() * 1000)
        }

        # 1. Chuẩn hóa JSON và Ký (ECDSA)
        raw_json_str = json.dumps(telemetry_data, sort_keys=True, separators=(',', ':'))
        signature = sign_payload(raw_json_str)

        # 2. Đóng gói Package
        full_package = {
            "payload": raw_json_str, 
            "signature": signature,
            "address": WALLET_ADDRESS
        }

        print("DAY LA TRUOC MA HOA" +json.dumps(full_package))  # In ra payload trước khi mã hóa để debug
        # 3. Mã hóa toàn bộ Package bằng AES-GCM
        encrypted_payload = encrypt_aes_gcm(json.dumps(full_package))
        # 4. Gửi lên Spring Boot
        print("DAY LA SAU KHI MA HOA" + encrypted_payload)
        try:
            r = requests.post(
                SPRING_BOOT_URL,
                data=encrypted_payload,
                headers={'Content-Type': 'text/plain'},
                timeout=5
            )

            if r.status_code == 200:
                print(f"[{time.strftime('%H:%M:%S')}] Nonce {nonce_counter} | Gửi bảo mật thành công.")
            elif r.status_code == 401:
                print(f"[BỊ CHẶN] Server từ chối: UAV chưa được cấp phép (Lỗi Whitelist)!")
            elif r.status_code == 403:
                print(f"[BỊ CHẶN] Server từ chối: Chữ ký số không hợp lệ (Lỗi ECDSA)!")
            else:
                print(f"[LỖI SERVER] HTTP {r.status_code}: {r.text}")

        except Exception as e:
            print(f"[CẢNH BÁO] Lỗi kết nối mạng đến Server: {e}")

        time.sleep(5)

except KeyboardInterrupt:
    print("\nNhận lệnh tắt... Đang dừng chương trình.")

finally:
    vehicle.close()
    print("Đã đóng kết nối với Drone an toàn.")