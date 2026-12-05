#!/bin/bash
# Captura cada pantalla del launcher en el emulador (1024x600, como la radio)
set -x
PKG=cl.rodrigo.autolauncher
OUT=capturas
mkdir -p $OUT
adb shell wm density 160
adb shell settings put global window_animation_scale 0
adb shell settings put global transition_animation_scale 0
adb shell settings put global animator_duration_scale 0
adb shell settings put global policy_control immersive.full=*
adb shell cmd uimode night no
adb logcat -c
# Esperar internet en el emulador
for i in $(seq 1 30); do adb shell ping -c 1 -W 2 tile.openfreemap.org >/dev/null 2>&1 && break; sleep 3; done
adb shell ping -c 1 -W 2 api.open-meteo.com
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
for p in ACCESS_FINE_LOCATION ACCESS_COARSE_LOCATION READ_CONTACTS RECORD_AUDIO; do
  adb shell pm grant $PKG android.permission.$p
done
adb shell cmd package set-home-activity $PKG/.MainActivity

# GPS: ruta recta por Angol a ~60 km/h (32 nudos)
LAT=-37.8030; LON=-72.7150
( for i in $(seq 1 3000); do
    LAT=$(echo "$LAT + 0.00015" | bc -l)
    adb emu geo fix $LON $LAT 80 9 32 >/dev/null 2>&1
    sleep 1
  done ) &
GPS=$!

# Primera apertura para crear carpetas de datos
adb shell am start -n $PKG/.MainActivity
sleep 15
adb shell am force-stop $PKG

prefs() {  # $1 = líneas XML
  cat > /tmp/launcher.xml <<XML
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="night_mode">day</string>
    <long name="update_checked" value="9999999999999" />
    <string name="greet_name">Rodrigo</string>
$1
</map>
XML
  adb shell am force-stop $PKG
  adb push /tmp/launcher.xml /data/local/tmp/launcher.xml
  adb shell "run-as $PKG sh -c 'mkdir -p /data/data/$PKG/shared_prefs && cp /data/local/tmp/launcher.xml /data/data/$PKG/shared_prefs/launcher.xml'"
}

shot() {  # $1 = nombre, $2 = espera
  sleep ${2:-35}
  adb exec-out screencap -p > $OUT/$1.png
}

home() { adb shell am start -n $PKG/.MainActivity; }

prefs '<boolean name="cockpit" value="false" /><string name="theme">dark</string>'
home; shot 01_clasico 45
prefs '<boolean name="cockpit" value="true" /><string name="theme">dark</string>'
home; shot 02_cockpit_oscuro
prefs '<boolean name="cockpit" value="true" /><string name="theme">aurora</string>'
home; shot 03_cockpit_aurora
prefs '<boolean name="cockpit" value="true" /><string name="theme">graphite</string>'
home; shot 04_cockpit_grafito
prefs '<boolean name="cockpit" value="true" /><boolean name="modern" value="true" /><string name="theme">light</string>'
home; shot 05_moderno_claro 70
prefs '<boolean name="cockpit" value="true" /><boolean name="modern" value="true" /><string name="theme">dark</string>'
home; shot 06_moderno_oscuro 70
prefs '<boolean name="cockpit" value="true" /><boolean name="neon" value="true" /><string name="theme">dark</string>'
home; shot 07_neon 70

# Pantallas secundarias (con el diseño Moderno claro de fondo)
prefs '<boolean name="cockpit" value="true" /><boolean name="modern" value="true" /><string name="theme">light</string>'
home; sleep 20
adb shell am start -n $PKG/.WeatherActivity
shot 08_clima 30
adb shell input keyevent KEYCODE_BACK

kill $GPS 2>/dev/null
adb logcat -d -b crash > $OUT/crash.txt
adb logcat -d | grep -i -E 'maplibre|FATAL|AndroidRuntime|autolauncher' | tail -300 > $OUT/log.txt
adb shell wm size; adb shell wm density
ls -la $OUT
exit 0
