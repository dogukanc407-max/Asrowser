# Sanal telefonda acar, ekranlari gezer, cokme olup olmadigina bakar.
# Ekran goruntuleri kayda base64 olarak yazilir.
set -e
P=com.asrowser.app
sudo apt-get install -y -q imagemagick >/dev/null 2>&1 || true
shot() {
  adb exec-out screencap -p > s.png
  convert s.png -resize 270x -quality 60 s.jpg
  echo "RESIM-BASLA $1"; base64 -w 200 s.jpg; echo "RESIM-BITIR"
}
tap() {
  adb shell uiautomator dump /sdcard/u.xml >/dev/null
  xy=$(adb shell cat /sdcard/u.xml | python3 -c 'import sys,re
for n in re.findall(r"<node [^>]*>", sys.stdin.read()):
    a=dict(re.findall(r"([\w-]+)=\"([^\"]*)\"", n))
    if sys.argv[1] in (a.get("text"), a.get("content-desc")):
        x1,y1,x2,y2=map(int,re.findall(r"\d+",a["bounds"])); print((x1+x2)//2,(y1+y2)//2); break
' "$1")
  if [ -z "$xy" ]; then echo "BULUNAMADI: $1"; exit 1; fi
  adb shell input tap $xy
  sleep 3
}
open_url() { adb shell am start -W -a android.intent.action.VIEW -d https://example.com -n $P/.MainActivity; sleep 15; }
adb install app/build/outputs/apk/debug/app-debug.apk
adb logcat -c
adb shell am start -W -n $P/.MainActivity; sleep 20
shot ana
open_url; shot gecko
tap "Menu"; tap "Settings"; shot en
tap "Language"; tap "Deutsch"; sleep 5; shot de
tap "Sprache"; tap "Русский"; sleep 5; shot ru
tap "Язык"; tap "Français"; sleep 5; shot fr
tap "Langue"; tap "Español"; sleep 5; shot es
tap "Idioma"; tap "Türkçe"; sleep 5; shot tr
tap "Kapat"; shot sayfa
tap "Ana sayfa"; shot ana_tr
if adb logcat -d | grep -E -A30 "FATAL EXCEPTION"; then echo "COKME VAR"; exit 1; fi
adb shell pidof $P
echo "UYGULAMA ACIK VE CALISIYOR"
