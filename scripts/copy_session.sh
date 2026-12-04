#!/system/bin/sh
set -e
SRC=net.neet.zoom
DST=net.neet.zoom.dev
JSON=/data/local/tmp/zoom_session_xfer.json
APK=$(pm path "$DST" | cut -d: -f2)
SRC_UID=$(stat -c %u /data/data/$SRC)
DST_UID=$(stat -c %u /data/data/$DST)
APP_PROCESS=/system/bin/app_process64
[ -x "$APP_PROCESS" ] || APP_PROCESS=/system/bin/app_process
echo "apk=$APK src_uid=$SRC_UID dst_uid=$DST_UID"
rm -f "$JSON"
su "$SRC_UID" -c "CLASSPATH=$APK $APP_PROCESS /system/bin net.neet.zoom.SessionPort dump $SRC $JSON"
if [ ! -s "$JSON" ]; then
  echo "dump produced empty file" >&2
  exit 1
fi
chmod 600 "$JSON"
su "$DST_UID" -c "CLASSPATH=$APK $APP_PROCESS /system/bin net.neet.zoom.SessionPort import $DST $JSON"
rm -f "$JSON"
echo ok
