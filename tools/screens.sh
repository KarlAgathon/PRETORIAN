#!/usr/bin/env bash
# Screenshots of the real app on an Android TV emulator (owner 30.12.2026).
# Uses ONLY a public, free list (iptv-org). Never the owner's playlist or credentials.
# $1 = steps, separated by ';' :  shot NAME | key KEYCODE[xN] | wait SECONDS
set -u
PKG=com.pretorian.tv.beta
OUT=screens; mkdir -p $OUT
LIST="${LIST_URL:-https://iptv-org.github.io/iptv/countries/ba.m3u}"
adb wait-for-device
adb shell settings put global window_animation_scale 0 || true
adb install -r app.apk
adb shell monkey -p $PKG -c android.intent.category.LEANBACK_LAUNCHER 1 || adb shell monkey -p $PKG 1
sleep 15
adb shell am force-stop $PKG
adb root; sleep 3
D=/data/data/$PKG/shared_prefs
adb shell "mkdir -p $D"
adb pull $D/pretorian.xml pre.xml 2>/dev/null || echo '<?xml version="1.0" encoding="utf-8" standalone="yes" ?><map></map>' > pre.xml
python3 - "$LIST" <<'P'
import sys,json,html,re
lst=sys.argv[1]
pl=[{"id":"public1","name":"Javna lista (iptv-org)","type":"M3U","server":"","user":"","pass":"","url":lst,
     "active":True,"live":True,"vod":False,"series":False,"exp":"","mac":"","serial":"","devid":"","devid2":""}]
x=open('pre.xml').read()
add=('<string name="playlists">%s</string><boolean name="onboard_done" value="true" />'
     '<string name="app_lang">bs</string><string name="pl_open">public1</string>')%html.escape(json.dumps(pl))
for k in ("playlists","onboard_done","app_lang","pl_open"):
    x=re.sub(r'<[^>]+name="%s"[^>]*?(/>|>.*?</\w+>)'%k,'',x,flags=re.S)
x=x.replace('</map>',add+'</map>') if '</map>' in x else x.replace('<map />','<map>'+add+'</map>')
open('pretorian.xml','w').write(x)
P
adb push pretorian.xml $D/pretorian.xml
U=$(adb shell stat -c %u /data/data/$PKG | tr -d '\r')
adb shell "chown $U:$U $D $D/pretorian.xml; chmod 660 $D/pretorian.xml; restorecon -R /data/data/$PKG" || true
adb shell monkey -p $PKG -c android.intent.category.LEANBACK_LAUNCHER 1 || adb shell monkey -p $PKG 1
sleep 60
adb exec-out screencap -p > $OUT/00_start.png
IFS=';' read -ra S <<< "$1"
for s in "${S[@]}"; do
  set -- $s
  case "$1" in
    shot) adb exec-out screencap -p > "$OUT/$2.png" ;;
    wait) sleep "$2" ;;
    key) k="${2%x*}"; n=1; [[ "$2" == *x* ]] && n="${2##*x}"
         for i in $(seq 1 $n); do adb shell input keyevent "KEYCODE_$k"; sleep 1.2; done ;;
  esac
done
adb logcat -d -s AndroidRuntime:E > $OUT/crash.txt || true
