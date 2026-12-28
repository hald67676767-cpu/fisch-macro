mkdir -p shots
a() { adb shell "$@"; }
shot() { sleep "${2:-3}"; adb exec-out screencap -p > "shots/$1.png"; }
a wm size 2504x2256; a wm density 420; sleep 20
adb install -r -g app/build/outputs/apk/debug/app-debug.apk
a appops set com.fischmacro PROJECT_MEDIA allow
a am start -n com.fischmacro/.MainActivity; shot 1-setup 8
a settings put secure enabled_accessibility_services com.fischmacro/com.fischmacro.MacroService
a settings put secure accessibility_enabled 1
sleep 5; a input keyevent HOME; shot 2-menu 8
a input tap 683 245; shot 3-rods
a input swipe 683 650 683 300 200; sleep 1; a input swipe 683 650 683 300 200; shot 4-rods-end
a input tap 683 413; shot 5-black-fairy
a input tap 1008 245; shot 6-force-on
a input tap 373 245; shot 7-running 25
a input tap 1315 245; shot 8-recording 6
a input tap 1315 245; shot 9-saved 4
a ls -l /sdcard/Movies/FischMacro > shots/videos.txt 2>&1
a input tap 373 245; shot 10-stopped
a input tap 1528 245; shot 11-bubble
a input tap 79 229; shot 12-restored
a input tap 1650 245; shot 13-off-asks 1
a input tap 1650 245; shot 14-off 3
adb logcat -d | grep -E "AndroidRuntime|FATAL| E fisch|com.fischmacro.*Exception" | tail -60 > shots/log.txt
