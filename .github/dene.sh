# Uygulamayi sanal telefonda acar, bir adrese gider ve cokme olup olmadigina bakar.
set -e
adb install app/build/outputs/apk/debug/app-debug.apk
adb logcat -c
adb shell am start -W -n com.asrowser.app/.MainActivity
sleep 20
adb shell am start -W -a android.intent.action.VIEW -d https://example.com -n com.asrowser.app/.MainActivity
sleep 20
if adb logcat -d | grep -E -A30 "FATAL EXCEPTION"; then echo "COKME VAR"; exit 1; fi
adb shell pidof com.asrowser.app
echo "UYGULAMA ACIK VE CALISIYOR"
