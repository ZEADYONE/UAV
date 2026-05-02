import collections
import collections.abc
collections.MutableMapping = collections.abc.MutableMapping

from dronekit import connect
import time
import requests
import json
import os

from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives import serialization
import base64

from cryptography.hazmat.primitives import hashes
from cryptography.hazmat.primitives.ciphers import Cipher, algorithms, modes
from cryptography.hazmat.backends import default_backend

# ================== CONFIG ==================
SPRING_BOOT_URL = os.environ.get("SPRING_BOOT_URL", "http://localhost:8080/api/uav/telemetry")
DRONE_ID = "UAV-001"

# Dán PRIVATE KEY (Base64) tạo từ script trên vào đây
PRIVATE_KEY_B64 = "MIGHAgEAMBMGByqGSM49AgEGCCqGSM49AwEHBG0wawIBAQQg0Ndd5pDKwixkhGnE5wRT46T+p03xAcUdj/hNdkAhiAuhRANCAAQZZDY1W/kohs3mDBGDYIUnT85JAFLcgg+kKW6ky07ezq5i204QhV9nc/nppSZOW1sod0DLabY8f9QJ1qtgjQIl"
AES_KEY = os.environ.get("AES_KEY", "12345678901234567890123456789012").encode()

# Load Private Key object
try:
    priv_bytes = base64.b64decode(PRIVATE_KEY_B64)
    private_key = serialization.load_der_private_key(priv_bytes, password=None, backend=default_backend())
except Exception:
    print("[LỖI] Private Key không hợp lệ!")
    exit()

# ================== FUNCTIONS ==================

def encrypt_aes_gcm_with_aad(plaintext: str, aad: str):
    """Mã hóa AES-GCM với AAD"""
    iv = os.urandom(12) 
    cipher = Cipher(algorithms.AES(AES_KEY), modes.GCM(iv))
    encryptor = cipher.encryptor()
    
    # Nạp AAD (Chính là Drone ID)
    encryptor.authenticate_additional_data(aad.encode('utf-8'))
    
    ciphertext = encryptor.update(plaintext.encode('utf-8')) + encryptor.finalize()
    tag = encryptor.tag
    return iv.hex() + ":" + (ciphertext + tag).hex()

def sign_payload(data_string: str):
    """Ký ECDSA """
    signature = private_key.sign(
        data_string.encode('utf-8'),
        ec.ECDSA(hashes.SHA256())
    )
    return base64.b64encode(signature).decode('utf-8')

# ================== MAIN PROCESS ==================
print(f"KHỞI ĐỘNG UAV SECURE TELEMETRY | ID: {DRONE_ID}")

vehicle = connect('udp:0.0.0.0:14550', wait_ready=True, timeout=30)
nonce_counter = int(time.time_ns())

try:
    while True:
        nonce_counter += 1
        loc = vehicle.location.global_relative_frame

        if loc.lat is None or loc.lon is None:
            time.sleep(2)
            continue

        telemetry_data = {
            "droneId": DRONE_ID,
            "lat": round(loc.lat, 7),
            "lng": round(loc.lon, 7),
            "altitude": round(loc.alt, 2),
            "speed": round(vehicle.groundspeed, 2),
            "heading": vehicle.heading if vehicle.heading else 0,
            "battery": vehicle.battery.level if vehicle.battery else 0,
            "mode": str(vehicle.mode.name) if vehicle.mode else "UNKNOWN",
            "nonce": nonce_counter,
            "timestamp": int(time.time() * 1000)
        }

        # 1. Ký dữ liệu chuẩn
        raw_json_str = json.dumps(telemetry_data, sort_keys=True, separators=(',', ':'))
        signature_b64 = sign_payload(raw_json_str)

        # 2. Đóng gói Két sắt (Payload + Signature)
        full_package = {
            "payload": raw_json_str, 
            "signature": signature_b64
        }

        # 3. Mã hóa bằng AES-GCM, dùng DRONE_ID làm AAD
        encrypted_payload = encrypt_aes_gcm_with_aad(json.dumps(full_package), DRONE_ID)
        
        # 4. Gắn DRONE_ID ra ngoài bì thư (Để Server check Whitelist trước)
        post_data = {
            "droneId": DRONE_ID,
            "encryptedData": encrypted_payload
        }

        try:
            r = requests.post(SPRING_BOOT_URL, json=post_data, timeout=5)
            if r.status_code == 200:
                print(f"[{time.strftime('%H:%M:%S')}] Nonce {nonce_counter} | OK")
            else:
                print(f"[HTTP {r.status_code}] {r.text}")
        except Exception as e:
            print(f"[LỖI MẠNG] {e}")

        time.sleep(5)

except KeyboardInterrupt:
    vehicle.close()