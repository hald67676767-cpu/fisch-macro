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
a input tap 684 300; shot 3-rods
a input swipe 684 650 684 420 400; shot 4-rods-scrolled
a input tap 684 470; shot 5-chosen
a input tap 374 300; shot 6-running 8
a input tap 1015 300; shot 7-recording 5
a input tap 1015 300; shot 8-saved 4
a ls -l /sdcard/Movies/FischMacro > shots/videos.txt 2>&1
a input tap 374 300; sleep 2
a dumpsys window windows | grep -A14 "com.fischmacro" | grep -E "Window #|mFrame|frame=" > shots/windows.txt
adb logcat -d | grep -E "AndroidRuntime|FATAL|fisch" | grep -v "PackageManager\|ActivityManager" | tail -80 > shots/log.txt
