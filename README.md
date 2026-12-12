# My Launcher — Pool Edition

Launcher Android (Kotlin + Jetpack Compose + Material 3). Màn hình chính là **một bàn bida 9:16**: mỗi ứng dụng
trên máy là một viên bi (icon app cắt tròn), vật lý mô phỏng như bida thật.

## Cách chơi

- **Ngắm**: chạm hoặc kéo trên bàn. Đường ngắm cho thấy điểm chạm đầu tiên, hướng bi bị đánh bay đi (vàng)
  và hướng bi trắng lệch sau va chạm (xanh).
- **Thanh KÉO NHẸ**: chỉnh xoáy bi trắng. Trái = *kéo* (bi trắng lùi lại sau va chạm), giữa = đánh thẳng,
  phải = *đẩy* (bi trắng chạy theo).
- **Thanh LỰC**: chạm / kéo ngang để chọn lực, **thả tay là đánh** (gậy kéo lùi theo lực). Kéo ra xa theo chiều
  dọc rồi thả để huỷ cú đánh.
- **Ô riêng**: bi rơi vào lỗ không biến mất mà vào dãy ô bên dưới bàn. Chạm ô để mở app, giữ ô để trả bi về bàn.
- Giữ ngón tay lên một viên bi trên bàn để mở thẳng app đó.
- Nút bên phải: tìm kiếm (Spotlight), xếp lại bàn, cài đặt (bộ biểu tượng, ẩn app...).
- Bi trắng rơi lỗ sẽ tự hồi sinh ở đầu bàn. App dùng nhiều nhất được xếp ở hàng gần bi trắng nhất.

## Vật lý (`PoolEngine.kt`)

Thuần Kotlin, không phụ thuộc Android. Bi có vận tốc và xoáy; ma sát trượt kéo bi về trạng thái lăn
(nên cú kéo / đẩy hoạt động đúng như thật), va chạm bi–bi đàn hồi ~0.96, va băng có hao hụt theo tốc độ,
6 lỗ (4 góc + 2 giữa). Các hằng số (`maxSpeed`, `rollDecel`, `slideDecel`, `ballRestitution`,
`cushionRestitution`) chỉnh ở đầu class `PoolEngine`.

## Build và ký APK

Build: GitHub Actions (`.github/workflows/build.yml`) → artifact `MyLauncher-debug-apk`.

Để các bản build **cài đè** lên nhau, APK phải luôn ký bằng cùng một khoá. Khoá không nằm trong repo (repo công khai),
mà lưu trong GitHub Secrets:

1. Chạy `bash scripts/make-keystore.sh` (hoặc dùng keystore có sẵn) — script in ra 4 giá trị.
2. Repo → Settings → Secrets and variables → Actions, tạo: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
3. Từ lần build kế tiếp, log CI in vân tay SHA-256 của chữ ký để đối chiếu.

Không có secret thì build vẫn chạy, nhưng ký bằng debug key ngẫu nhiên của runner (không cài đè được).
Build cục bộ: đặt biến môi trường `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
