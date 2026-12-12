#!/usr/bin/env bash
# Tạo keystore ký APK cố định (để cài đè các bản build) và in ra 4 giá trị cần dán vào GitHub Secrets.
# Chạy:  bash scripts/make-keystore.sh
# Keystore được ghi vào thư mục keys/ (đã nằm trong .gitignore) — KHÔNG commit, KHÔNG gửi cho ai.
set -euo pipefail
mkdir -p keys
KS=keys/mylauncher-release.jks
ALIAS=mylauncher
if [ -f "$KS" ]; then echo "Đã có $KS — giữ nguyên (xoá file nếu muốn tạo khoá mới)"; exit 1; fi
PASS=$(LC_ALL=C tr -dc 'A-Za-z0-9' </dev/urandom | head -c 28)
keytool -genkeypair -keystore "$KS" -storetype PKCS12 -alias "$ALIAS" -keyalg RSA -keysize 4096 -validity 36500 \
  -storepass "$PASS" -keypass "$PASS" -dname "CN=My Launcher, OU=Personal, O=Me, C=VN"
echo
echo "=== Thêm 4 secret vào GitHub: Settings → Secrets and variables → Actions → New repository secret ==="
echo "KEYSTORE_BASE64   = $(base64 -w0 "$KS" 2>/dev/null || base64 "$KS" | tr -d '\n')"
echo "KEYSTORE_PASSWORD = $PASS"
echo "KEY_ALIAS         = $ALIAS"
echo "KEY_PASSWORD      = $PASS"
echo
echo "Vân tay SHA-256 của khoá (để đối chiếu):"
keytool -list -v -keystore "$KS" -storepass "$PASS" | grep SHA256
echo
echo "Sao lưu file $KS ở nơi an toàn: mất khoá = không cài đè được nữa."
