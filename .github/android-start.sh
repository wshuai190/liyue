#!/bin/sh
# The release build, with its unused code left out, has to start on a phone that never had the app:
# only then is Python unpacked, by classes that are easily left out too much. Packing the engine runs Python twice.
set -e
apk=$(ls app/build/outputs/apk/release/*x86_64*.apk)
adb install -r "$apk"
adb logcat -c
adb shell am start -W -n com.wshuai.liyue/.MainActivity
for i in $(seq 60); do
  sleep 2
  if adb logcat -d -b crash | grep -q "Process: com.wshuai.liyue,"; then adb logcat -d -b crash; exit 1; fi
  if adb logcat -d -s Liyue | grep -q "Could not pack"; then adb logcat -d -s Liyue; exit 1; fi
  if adb logcat -d -s Liyue | grep "engine packed"; then echo "The release build is ready after $((i * 2)) s"; exit 0; fi
done
adb logcat -d | tail -200
exit 1
