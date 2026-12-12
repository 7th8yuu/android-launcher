#!/usr/bin/env bash
# Smoke test: mở launcher bàn bida, kéo ngang để ngắm, thanh KÉO NHẸ, nút bi vị trí đánh, đánh bằng thanh LỰC,
# thử Spotlight / Cài đặt, chụp ảnh, kiểm tra crash.
set -x
mkdir -p out
adb install -r apk/*.apk || { echo "INSTALL FAILED" > out/result.txt; exit 1; }
adb shell input keyevent 82

SIZE=$(adb shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1)
W=${SIZE%x*}; H=${SIZE#*x}

shot() { adb exec-out screencap -p > "out/$1.png"; }

find_text() {
  adb shell uiautomator dump /sdcard/ui.xml > /dev/null 2>&1
  adb pull /sdcard/ui.xml out/ui.xml > /dev/null 2>&1
  python3 - "$1" <<'PY'
import sys, re, xml.etree.ElementTree as ET
t = sys.argv[1].lower()
try:
    tree = ET.parse('out/ui.xml')
except Exception:
    sys.exit(0)
for n in tree.iter('node'):
    txt = (n.get('text') or '') + ' ' + (n.get('content-desc') or '')
    if t in txt.lower():
        m = re.match(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]', n.get('bounds') or '')
        if m:
            print((int(m.group(1)) + int(m.group(3))) // 2, (int(m.group(2)) + int(m.group(4))) // 2)
            break
PY
}
tap_text()  { read -r X Y < <(find_text "$1"); if [ -n "$X" ]; then adb shell input tap "$X" "$Y"; echo "tapped '$1' at $X,$Y"; else echo "NOT FOUND: $1"; fi; }

# Kéo thanh LỰC chính xác: DOWN ở x1, MOVE tới x2, (chụp ảnh nếu có), UP ở x2. `input swipe` trên máy ảo chậm chỉ gửi vài
# sự kiện MOVE đầu nên lực luôn ~20%; motionevent cho vị trí thả tay đúng như mong muốn. Không có thì dùng swipe.
power_shot() { # $1=x1 $2=x2 $3=y $4=tên ảnh chụp khi đang kéo (tuỳ chọn)
  if adb shell input motionevent DOWN "$1" "$3" 2>/dev/null; then
    adb shell input motionevent MOVE "$2" "$3"
    [ -n "$4" ] && { sleep 0.6; shot "$4"; }
    adb shell input motionevent UP "$2" "$3"
  else
    echo "motionevent không có, dùng swipe"
    adb shell input swipe "$1" "$3" "$2" "$3" 700
  fi
}

adb logcat -c

# 0) Ứng dụng khởi động: Xin chào -> Quyền -> Mặc định -> Xong
adb shell am start -n com.example.mylauncher/.OnboardingActivity
sleep 4;  shot 00_hello
tap_text "Bắt đầu";  sleep 2;  shot 00b_permissions
tap_text "Tiếp tục"; sleep 2;  shot 00c_default
tap_text "Để sau";   sleep 2;  shot 00d_done

# 1) Đặt làm launcher mặc định rồi về màn hình chính (bàn bida)
adb shell cmd package set-home-activity com.example.mylauncher/.MainActivity
adb shell input keyevent KEYCODE_HOME
sleep 8;  shot 01_home

# Tìm vị trí các điều khiển qua chữ / mô tả trên màn hình
read -r PX PY < <(find_text "LỰC")
read -r DX DY < <(find_text "KÉO NHẸ")
read -r SX SY < <(find_text "Vị trí đánh")
echo "power bar centre=$PX,$PY  fine-aim bar centre=$DX,$DY  spin ball centre=$SX,$SY"
if [ -n "$PX" ] && [ -n "$DX" ]; then
  D=$((DX - PX))
  PL=$((PX - D * 4 / 10)); PR=$((PX + D * 4 / 10))   # ~ 7% .. 93% bề rộng thanh lực
else
  PL=$((W * 20 / 100)); PR=$((W * 50 / 100)); PY=$((H * 94 / 100)); DX=$((W * 74 / 100)); DY=$PY
fi
[ -z "$SX" ] && SX=$((W * 10 / 100)) && SY=$PY

TBL_TOP=$((H * 8 / 100)); TBL_H=$((H * 60 / 100)); MID_Y=$((TBL_TOP + TBL_H * 55 / 100))

# 1b) Cú phá: bi trắng đánh thẳng lên vào ĐỈNH tam giác, lực tối đa, đánh giữa
adb shell input tap "$SX" "$SY"; sleep 0.5
power_shot "$PL" "$PR" "$PY" 02a_break_dragging
sleep 0.5; shot 02a_break_0
sleep 0.8; shot 02a_break_1
sleep 6;   shot 02a_break_2
tap_text "Xếp lại bàn"; sleep 2; shot 02a_break_reset

# 2) Nút bi (vị trí đánh): chấm lên-phải (đẩy + xoáy phải), xuống-trái (kéo + xoáy trái), rồi về giữa
BR=$((W * 4 / 100))
adb shell input tap $((SX + BR)) $((SY - BR)); sleep 1; shot 02_spin_up_right
adb shell input tap $((SX - BR)) "$((SY + BR))"; sleep 1; shot 02b_spin_down_left

# 3) Ngắm bằng cách KÉO NGANG trên bàn (chạm không còn đặt hướng), tinh chỉnh bằng thanh KÉO NHẸ, rồi đánh bằng thanh LỰC
adb shell input tap $((W * 20 / 100)) "$MID_Y"; sleep 1; shot 03_tap_must_not_aim
adb shell input swipe $((W * 30 / 100)) "$MID_Y" $((W * 62 / 100)) "$MID_Y" 500; sleep 1; shot 03b_drag_right
i=0
for plan in "R 28 up" "L 55 mid" "R 20 pull" "L 32 follow" "R 50 mid" "L 12 up"; do
  set -- $plan
  DXP=$((W * $2 / 100))
  if [ "$1" = "R" ]; then X1=$((W * 25 / 100)); X2=$((X1 + DXP)); else X1=$((W * 75 / 100)); X2=$((X1 - DXP)); fi
  adb shell input swipe "$X1" "$MID_Y" "$X2" "$MID_Y" 450; sleep 0.6
  # tinh chỉnh: kéo thanh KÉO NHẸ một đoạn dài (chỉ xoay vài độ)
  adb shell input swipe $((DX - W * 6 / 100)) "$DY" $((DX + W * 6 / 100)) "$DY" 500; sleep 0.6
  case "$3" in
    up)     adb shell input tap $((SX + BR / 2)) $((SY - BR)) ;;
    pull)   adb shell input tap "$SX" $((SY + BR)) ;;
    follow) adb shell input tap $((SX - BR)) $((SY - BR / 2)) ;;
    mid)    adb shell input tap "$SX" "$SY" ;;
  esac
  sleep 0.6
  [ $i -eq 0 ] && shot 03c_aim_fine
  echo "swipe power bar $PL,$PY -> $PR,$PY (W=$W H=$H PX=$PX DX=$DX SX=$SX)" | tee -a out/swipes.txt
  if [ $i -eq 0 ]; then
    power_shot "$PL" "$PR" "$PY" 03d_dragging_power         # chụp giữa lúc đang kéo lực
  elif [ $((i % 2)) -eq 1 ]; then
    power_shot "$PL" $((PL + (PR - PL) * 6 / 10)) "$PY"      # lực ~60%
  else
    power_shot "$PL" "$PR" "$PY"                             # lực tối đa
  fi
  sleep 1.2; [ $i -le 1 ] && shot "04_moving_$i"
  sleep 4;   shot "05_after_shot_$i"
  i=$((i + 1))
done

# 4) Nút bên phải: Spotlight, Cài đặt, Xếp lại bàn
tap_text "Tìm kiếm"; sleep 2; shot 06_spotlight
adb shell input text "12+30"; sleep 2; shot 06b_spotlight_calc
adb shell input keyevent KEYCODE_BACK; sleep 1
adb shell input keyevent KEYCODE_BACK; sleep 2; shot 06c_back
tap_text "Cài đặt"; sleep 2; shot 07_settings
adb shell input keyevent KEYCODE_BACK; sleep 2; shot 07b_settings_back
tap_text "Xếp lại bàn"; sleep 2; shot 08_rerack

# 5) Mở ứng dụng bằng cách chạm / đặt ngón tay lên một viên bi rồi nhấc tay (icon phóng to) rồi quay lại
adb shell input swipe $((W / 2)) $((TBL_TOP + TBL_H * 34 / 100)) $((W / 2)) $((TBL_TOP + TBL_H * 34 / 100)) 1800 &   # đặt tay lên bi: hiện tên
sleep 1.0; shot 09_peek_label; wait                                                                                   # nhấc tay: mở app
sleep 0.3; shot 09_launching_a
sleep 3; shot 09_launching_b
adb shell input keyevent KEYCODE_HOME
sleep 0.4; shot 10_returning_a
sleep 2;   shot 10_returning_b

adb logcat -d > out/logcat.txt
grep -E "MyLauncher" out/logcat.txt > out/mylauncher_log.txt || true
if grep -E "FATAL EXCEPTION|AndroidRuntime: Process: com.example.mylauncher" out/logcat.txt > /dev/null; then
  echo "CRASH" > out/result.txt
  grep -B2 -A30 "FATAL EXCEPTION" out/logcat.txt | head -150 >> out/result.txt
  cat out/result.txt
  exit 1
fi
echo "OK: không có crash" > out/result.txt
echo "--- các cú đánh (góc ngắm / kéo-đẩy / xoáy ngang / lực) ---" >> out/result.txt
grep "pool: fire" out/mylauncher_log.txt >> out/result.txt || echo "(không có cú đánh nào)" >> out/result.txt
