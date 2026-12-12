#!/usr/bin/env bash
# Smoke test: mở launcher bàn bida, ngắm + đánh vài cú bằng thanh LỰC, thử Spotlight / Cài đặt, chụp ảnh, kiểm tra crash.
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

# Tìm vị trí 2 thanh điều khiển qua chữ trên thanh
read -r PX PY < <(find_text "LỰC")
read -r DX DY < <(find_text "KÉO NHẸ")
echo "power bar centre=$PX,$PY  draw bar centre=$DX,$DY"
if [ -n "$PX" ] && [ -n "$DX" ]; then
  D=$((DX - PX))
  PL=$((PX - D * 4 / 10)); PR=$((PX + D * 4 / 10))   # ~ 7% .. 93% bề rộng thanh lực
else
  PL=$((W * 15 / 100)); PR=$((W * 45 / 100)); PY=$((H * 94 / 100)); DX=$((W * 62 / 100)); DY=$PY
fi

# 2) Chỉnh thanh KÉO NHẸ sang phải (đẩy) rồi sang trái (kéo)
adb shell input tap $((DX + (DX - PX) / 3)) "$DY"; sleep 1; shot 02_draw_follow
adb shell input tap $((DX - (DX - PX) / 3)) "$DY"; sleep 1; shot 02b_draw_pull
adb shell input tap "$DX" "$DY"; sleep 1

# 3) Ngắm vào các điểm khác nhau trên bàn rồi đánh bằng thanh LỰC (thả tay là bắn)
TBL_TOP=$((H * 8 / 100)); TBL_H=$((H * 60 / 100))
i=0
for pt in "50 20" "30 30" "70 30" "20 45" "80 45" "50 35"; do
  set -- $pt
  AX=$((W * $1 / 100)); AY=$((TBL_TOP + TBL_H * $2 / 100))
  adb shell input tap "$AX" "$AY"; sleep 1
  [ $i -eq 0 ] && shot 03_aim
  echo "swipe power bar $PL,$PY -> $PR,$PY (W=$W H=$H PX=$PX DX=$DX)" | tee -a out/swipes.txt
  if [ $i -eq 0 ]; then
    adb shell input swipe "$PL" "$PY" "$PR" "$PY" 1800 &   # chụp giữa lúc đang kéo lực
    sleep 1.1; shot 03b_dragging_power; wait
  else
    adb shell input swipe "$PL" "$PY" "$PR" "$PY" 700      # kéo lực rồi thả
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

# 5) Mở ứng dụng bằng cách giữ ngón tay lên một viên bi (icon phóng to) rồi quay lại
adb shell input swipe $((W / 2)) $((TBL_TOP + TBL_H * 22 / 100)) $((W / 2)) $((TBL_TOP + TBL_H * 22 / 100)) 900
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
