#!/bin/bash
# รันบน emulator: ติดตั้งแอป+ชุดทดสอบ แล้วเก็บผล/ภาพหน้าจอไว้ใน out/
adb logcat -c
gradle connectedDebugAndroidTest -Pabi=x86_64 -Pnomin --no-daemon > out/test.log 2>&1
code=$?
adb logcat -d -s System.out:I AndroidRuntime:E MPEG4Writer:W MediaMuxer:W > out/logcat.txt
cat app/build/outputs/androidTest-results/connected/debug/*.xml > out/results.xml 2>/dev/null
adb pull /sdcard/Download/shots/main.png out/main.png; adb pull /sdcard/Download/shots/frames.png out/frames.png
exit $code
