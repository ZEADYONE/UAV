# generate_standard_keys.py
from cryptography.hazmat.primitives.asymmetric import ec
from cryptography.hazmat.primitives import serialization
import base64

print("Đang đúc cặp khóa ECDSA chuẩn (SECP256R1) cho UAV...")

# Tạo Private Key
private_key = ec.generate_private_key(ec.SECP256R1())

# Xuất Private Key ra chuỗi Base64
priv_bytes = private_key.private_bytes(
    encoding=serialization.Encoding.DER,
    format=serialization.PrivateFormat.PKCS8,
    encryption_algorithm=serialization.NoEncryption()
)
priv_b64 = base64.b64encode(priv_bytes).decode('utf-8')

# Xuất Public Key ra chuỗi Base64
public_key = private_key.public_key()
pub_bytes = public_key.public_bytes(
    encoding=serialization.Encoding.DER,
    format=serialization.PublicFormat.SubjectPublicKeyInfo
)
pub_b64 = base64.b64encode(pub_bytes).decode('utf-8')

print("\n==== THÔNG TIN ĐỊNH DANH TỐI ƯU ====")
print(f"PRIVATE KEY (Dán vào UAV Simulator):")
print(priv_b64)
print("-" * 50)
print(f"PUBLIC KEY (Lưu vào cột public_key trong bảng uav_registry MySQL):")
print(pub_b64)
print("=========================================\n")