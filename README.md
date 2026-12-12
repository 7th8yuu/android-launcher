# My Launcher — Pool Edition

Launcher Android (Kotlin + Jetpack Compose + Material 3). Màn hình chính là **một bàn bida 9:16**: mỗi ứng dụng
trên máy là một viên bi (icon app cắt tròn), vật lý mô phỏng như bida thật.

## Cách chơi

- **Ngắm**: **kéo ngang** trên bàn để xoay hướng ngắm (kéo sang phải = xoay phải). Chạm đâu cũng không còn đặt
  hướng ngắm; chỉ kéo theo quãng đường. Đường ngắm cho thấy điểm chạm đầu tiên, hướng bi bị đánh bay đi (vàng)
  và hướng bi trắng lệch sau va chạm (xanh).
- **Thanh KÉO NHẸ**: cũng kéo ngang trái / phải nhưng chỉ xoay **cực nhỏ** (~0.04° mỗi dp, nhỏ hơn kéo trên bàn ~9 lần),
  để tinh chỉnh sau khi đã ngắm thô. Thước vạch cuộn theo ngón tay, đang kéo hiện góc đã chỉnh thêm.
- **Nút hình bi (vị trí đánh)**: kéo chấm đỏ trên viên bi trắng. Lên = *đẩy* (bi trắng chạy theo), xuống = *kéo*
  (bi trắng lùi lại sau va chạm), trái / phải = *xoáy ngang* (effet: bi rẽ khi chạm băng, và "ném" nhẹ bi bị đánh).
  Chạm gần tâm để về đánh giữa.
- **Thanh LỰC**: chạm / kéo ngang để chọn lực, **thả tay là đánh** (gậy kéo lùi theo lực). Kéo ra xa theo chiều
  dọc rồi thả để huỷ cú đánh. Tới ~70% lực là đánh thường (kéo / đẩy / dừng đúng như thật); **30% cuối (vùng đỏ) là cú
  PHÁ**: bi trắng nặng và nhanh hơn để cả khối tam giác bung ra.
- **Ô riêng**: bi rơi vào lỗ không biến mất mà vào dãy ô bên dưới bàn. Chạm ô để mở app, giữ ô để trả bi về bàn.
- **Chạm một viên bi để mở app đó**: đặt ngón tay lên bi thì hiện tên app (có vòng sáng), nhấc tay là mở; kéo đi chỗ khác
  để huỷ. (Chạm không đặt hướng ngắm nên không bao giờ bị lệch đường ngắm.)
- Nút bên phải: tìm kiếm (Spotlight), xếp lại bàn, cài đặt (bộ biểu tượng, ẩn app...).
- Bi trắng rơi lỗ sẽ tự hồi sinh ở đầu bàn.
- **Xếp bi hình tam giác**, đỉnh quay về phía bi trắng; app dùng nhiều nhất ở đỉnh, các hàng sau theo thứ tự dùng giảm dần.
- **Càng nhiều app, bi càng nhỏ**: tới 16 app giữ cỡ lớn nhất (bán kính 22dp), nhiều hơn thì nhỏ dần
  (~15dp với 27 app, ~12dp với 40, ~7dp với 90-100 app). Viền bàn và lỗ có kích thước tối thiểu theo dp nên lỗ vẫn dễ trúng.

## Vật lý (`PoolEngine.kt`)

Thuần Kotlin, không phụ thuộc Android. Bi có vận tốc và xoáy; ma sát trượt kéo bi về trạng thái lăn
(nên cú kéo / đẩy hoạt động đúng như thật), va chạm bi–bi đàn hồi ~0.96 kèm ma sát tiếp tuyến nhỏ khi có xoáy ngang,
va băng có hao hụt theo tốc độ và ma sát với xoáy ngang (đánh bên phải thì sau khi chạm băng bi rẽ sang phải),
6 lỗ (4 góc + 2 giữa). Các hằng số (`maxSpeed`, `rollDecel`, `slideDecel`, `ballRestitution`,
`cushionRestitution`, `WALL_MU`, `BALL_MU`) chỉnh trong `PoolEngine`.

## Build và ký APK

Build: GitHub Actions (`.github/workflows/build.yml`) → artifact `MyLauncher-debug-apk`.

Để các bản build **cài đè** lên nhau, APK phải luôn ký bằng cùng một khoá. Khoá không nằm trong repo (repo công khai),
mà lưu trong GitHub Secrets:

1. Chạy `bash scripts/make-keystore.sh` (hoặc dùng keystore có sẵn) — script in ra 4 giá trị.
2. Repo → Settings → Secrets and variables → Actions, tạo: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
3. Từ lần build kế tiếp, log CI in vân tay SHA-256 của chữ ký để đối chiếu.

Không có secret thì build vẫn chạy, nhưng ký bằng debug key ngẫu nhiên của runner (không cài đè được).
Build cục bộ: đặt biến môi trường `KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.
