#!/bin/zsh
set -eu
duo_root="${0:A:h:h:h}"
duo_java="${JAVA_HOME:-$(/usr/libexec/java_home -v 17 2>/dev/null || true)}"
if [[ ! -x "$duo_java/bin/java" ]]; then
  print "未找到本机JDK，请安装JDK17以上并配置JAVA_HOME后使用gradlew。"
  exit 1
fi
cd "$duo_root"
env JAVA_HOME="$duo_java" /bin/sh ./gradlew :frontend:android-app:assembleRehabDebug :frontend:android-app:assembleSportDebug :frontend:android-app:testRehabDebugUnitTest :frontend:android-app:testSportDebugUnitTest :frontend:android-app:lintRehabDebug :frontend:android-app:lintSportDebug --console=plain
print "已编译并检查两个版本。APK在frontend/android-app/build/outputs/apk下。"
read -r "duo_reply?按回车关闭："
