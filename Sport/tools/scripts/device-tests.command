#!/bin/zsh
set -eu
duo_root="${0:A:h:h:h}"
duo_adb="${ANDROID_HOME:-${HOME}/Library/Android/sdk}/platform-tools/adb"
duo_serial="${1:-emulator-5554}"
[[ "$duo_serial" == emulator-* ]] || { print "仅允许在专用模拟器验收，不操作实体手机。"; exit 1; }
duo_name="$("$duo_adb" -s "$duo_serial" emu avd name | head -1 | tr -d '\r')"
[[ "$duo_name" == Duo_Preview_API30 ]] || { print "不是本项目的专用模拟器，停止。"; exit 1; }
mkdir -p "$duo_root/artifacts/qa"
: "${DUO_TEST_PASSWORD:?请先启动 memory-only fixture 并设置同一 DUO_TEST_PASSWORD；不能使用正式账号。}"
for duo_variant in rehab sport; do
  if [[ "$duo_variant" == rehab ]]; then duo_count=35; else duo_count=7; fi
  duo_package="com.myobalance.duo${duo_variant}.preview"
  "$duo_adb" -s "$duo_serial" install -r "$duo_root/frontend/android-app/build/outputs/apk/$duo_variant/debug/app-$duo_variant-debug.apk"
  "$duo_adb" -s "$duo_serial" install -r "$duo_root/frontend/android-app/build/outputs/apk/androidTest/$duo_variant/debug/app-$duo_variant-debug-androidTest.apk"
  "$duo_adb" -s "$duo_serial" shell am instrument -w -r -e qaPassword "$DUO_TEST_PASSWORD" "$duo_package.test/androidx.test.runner.AndroidJUnitRunner" | tee "$duo_root/artifacts/qa/$duo_variant-instrumentation-v06-final.log"
  rg -q "^OK \\($duo_count tests\\)" "$duo_root/artifacts/qa/$duo_variant-instrumentation-v06-final.log" || { print "$duo_variant 验收未全部通过，请检查日志。"; exit 1; }
done
print "Rehab 35项、Sport 7项模拟器测试通过；测试偏好文件独立，不改写真实本机档案。"
