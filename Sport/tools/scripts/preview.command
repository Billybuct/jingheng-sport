#!/bin/zsh
set -eu
duo_root="${0:A:h:h:h}"
duo_sdk="${ANDROID_HOME:-${HOME}/Library/Android/sdk}"
duo_variant="${1:-sport}"
case "$duo_variant" in
  sport) duo_package="com.myobalance.duosport.preview" ;;
  rehab) duo_package="com.myobalance.duorehab.preview" ;;
  *) print "仅允许 sport 或 rehab"; exit 1 ;;
esac
duo_apk="$duo_root/frontend/android-app/build/outputs/apk/$duo_variant/debug/app-$duo_variant-debug.apk"
if [[ ! -f "$duo_apk" ]]; then
  print "尚未找到APK。请先打开桌面的“编译两个版本.command”。"
  read -r "duo_reply?按回车关闭："
  exit 1
fi
duo_serial=""
while read -r duo_candidate; do
  [[ -z "$duo_candidate" ]] && continue
  duo_name="$($duo_sdk/platform-tools/adb -s "$duo_candidate" emu avd name 2>/dev/null | head -1 | tr -d '\r')"
  if [[ "$duo_name" == "Duo_Preview_API30" ]]; then duo_serial="$duo_candidate"; break; fi
done < <("$duo_sdk/platform-tools/adb" devices | awk '$1 ~ /^emulator-/ && $2 == "device" {print $1}')
if [[ -z "$duo_serial" ]]; then
  duo_serial="emulator-5580"
  if "$duo_sdk/platform-tools/adb" devices | awk '{print $1}' | rg -q '^emulator-5580$'; then
    print "5580已被其他模拟器占用；请先手动打开Duo_Preview_API30再重试。本脚本不会关闭其他模拟器。"
    exit 1
  fi
  mkdir -p "$duo_root/artifacts/qa"
  nohup "$duo_sdk/emulator/emulator" -avd Duo_Preview_API30 -port 5580 -memory 1024 -cores 2 -no-audio -no-boot-anim -no-snapshot -gpu host -partition-size 1024 > "$duo_root/artifacts/qa/emulator-launch.log" 2>&1 < /dev/null &
fi
print "等待安卓模拟器启动（最多120秒）……"
duo_ready=false
for duo_attempt in {1..120}; do
  if [[ "$("$duo_sdk/platform-tools/adb" -s "$duo_serial" shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == "1" ]]; then duo_ready=true; break; fi
  sleep 1
done
if [[ "$duo_ready" != true ]]; then print "启动超时，请查看 $duo_root/artifacts/qa/emulator-launch.log"; exit 1; fi
"$duo_sdk/platform-tools/adb" -s "$duo_serial" install -r "$duo_apk"
"$duo_sdk/platform-tools/adb" -s "$duo_serial" shell am start -n "$duo_package/com.myobalance.duo.MainActivity"
print "已打开 $duo_variant 原生安卓预览。不会连接或改写腾讯云。"
