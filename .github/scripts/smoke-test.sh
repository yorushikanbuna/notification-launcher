#!/usr/bin/env bash
set -euo pipefail

package=com.yorushikanbuna.notificationlauncher
target=com.android.settings
android_api=${ANDROID_TEST_API:-36}
image="system-images;android-$android_api;default;x86_64"
emulator_log="$RUNNER_TEMP/notification-emulator.log"

sudo chmod a+rw /dev/kvm
"$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" 'platform-tools' 'emulator' "$image"
export PATH="$ANDROID_HOME/platform-tools:$PATH"
adb version
export ANDROID_AVD_HOME="$RUNNER_TEMP/notification-avd"
mkdir -p "$ANDROID_AVD_HOME"
printf 'no\n' | "$ANDROID_HOME/cmdline-tools/latest/bin/avdmanager" create avd \
    --name notification-test --package "$image" --device 'pixel_6'
"$ANDROID_HOME/emulator/emulator" -list-avds | grep -Fx notification-test
df -h "$ANDROID_AVD_HOME"
adb start-server
"$ANDROID_HOME/emulator/emulator" -avd notification-test -no-window -no-snapshot \
    -no-audio -no-boot-anim -gpu swiftshader_indirect > "$emulator_log" 2>&1 &
emulator_pid=$!

cleanup() {
    if [[ "$1" != 0 ]]; then
        tail -80 "$emulator_log"
        if [[ "$(adb get-state 2>/dev/null)" == device ]]; then
            timeout 10s adb shell dumpsys activity activities | tail -80 || true
            timeout 10s adb logcat -d -s AndroidRuntime ActivityManager ActivityTaskManager NotificationLauncher | tail -80 || true
            timeout 10s adb logcat -b events -d -s am_anr | tail -20 || true
        fi
    fi
    kill "$emulator_pid" 2>/dev/null || true
}
trap 'cleanup "$?"' EXIT

for attempt in {1..120}; do
    if ! kill -0 "$emulator_pid" 2>/dev/null; then
        echo 'The emulator stopped before Android finished booting.' >&2
        exit 1
    fi
    if [[ "$(timeout 5s adb shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" == 1 ]]; then
        break
    fi
    sleep 2
done
[[ "$(adb shell getprop sys.boot_completed | tr -d '\r')" == 1 ]]

adb shell svc power stayon true
adb shell locksettings set-disabled true
adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard

if [[ $# -eq 1 ]]; then
    actual_api=$(adb shell getprop ro.build.version.sdk | tr -d '\r')
    [[ "$actual_api" == "$android_api" ]]
    echo "Installing the signed APK on Android API $actual_api."
    adb install "$1"
    launch=$(adb shell am start -W -n "$package.release/$package.MainActivity" | tr -d '\r')
    printf '%s\n' "$launch"
    grep -Fx 'Status: ok' <<< "$launch"
    grep -Fx "Activity: $package.release/$package.MainActivity" <<< "$launch"
    exit 0
fi

adb install app/build/outputs/apk/debug/app-debug.apk

source=com.android.shell
resumed_field=topResumedActivity
if ((android_api < 29)); then
    # Android 8.1's notification shell command can grant access but cannot post notifications.
    source=com.yorushikanbuna.notificationfixture
    resumed_field=mResumedActivity
    adb install .github/fixtures/notification-source/build/outputs/apk/debug/notification-fixture-debug.apk
    adb shell appops set "$package" SYSTEM_ALERT_WINDOW ignore
    adb shell appops get "$package" SYSTEM_ALERT_WINDOW
else
    adb shell appops set "$package" SYSTEM_ALERT_WINDOW allow
fi

# The test notification senders have no launcher icon.
adb shell "run-as $package mkdir -p shared_prefs"
adb shell -T "run-as $package sh -c 'cat > shared_prefs/rule.xml'" <<EOF
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="source">$source</string>
    <string name="keyword">你好</string>
    <string name="target">$target</string>
    <boolean name="enabled" value="true" />
    <boolean name="return_home" value="true" />
</map>
EOF
adb shell appops set "$package" GET_USAGE_STATS allow
adb shell cmd notification allow_listener "$package/.TriggerService"
adb shell am start -W -n "$package/.MainActivity"

resumed() {
    adb shell dumpsys activity activities | awk -v field="$resumed_field" 'index($0, field) { print }'
}

post_notification() {
    if ((android_api < 29)); then
        result=$(adb shell am broadcast -f 0x20 -n "$source/.PostNotification" \
            --es title "$1" --es tag "$2" --es body "$3" | tr -d '\r')
        printf '%s\n' "$result"
        grep -Fx 'Broadcast completed: result=-1' <<< "$result"
    else
        adb shell cmd notification post -t "$1" "$2" "$3"
    fi
}

for attempt in {1..15}; do
    if [[ "$(resumed)" == *"$package/.MainActivity"* ]]; then
        break
    fi
    sleep 1
done
[[ "$(resumed)" == *"$package/.MainActivity"* ]]
adb exec-out screencap -p > "$RUNNER_TEMP/notification-launcher.png"
adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.HOME

for attempt in {1..15}; do
    if [[ "$(resumed)" != *"$package/"* && -n "$(resumed)" ]]; then
        break
    fi
    sleep 1
done
home=$(resumed)
[[ -n "$home" && "$home" != *"$package/"* && "$home" != *"$target/"* ]]

monitor_is_running() {
    local services
    services=$(adb shell dumpsys activity services "$package")
    grep -Fq 'isForeground=true' <<< "$services"
}

if ((android_api < 29)); then
    for attempt in {1..15}; do
        if monitor_is_running; then
            break
        fi
        sleep 1
    done
    monitor_is_running
    echo 'The notification listener stayed in foreground service mode while the app was on Home.'
fi

post_notification 你好 no-match 普通消息
for attempt in {1..5}; do
    [[ "$(resumed)" == "$home" ]]
    sleep 1
done
echo 'Keyword in the title only did not open the target app.'

wait_for_target() {
    for attempt in {1..20}; do
        if [[ "$(resumed)" == *"$target/"* ]]; then
            return 0
        fi
        sleep 1
    done
    echo 'The matching notification did not open the target app.' >&2
    return 1
}

posted_at=$SECONDS
post_notification 消息 match 对方说你好
wait_for_target
echo 'A matching notification opened the target app from the background.'

until [[ "$(resumed)" == "$home" ]]; do
    if ((SECONDS - posted_at > 145)); then
        echo 'The target app was still visible after the return timeout.' >&2
        exit 1
    fi
    sleep 2
done
if ((SECONDS - posted_at < 118)); then
    echo 'The target app returned to Home before two minutes.' >&2
    exit 1
fi
echo "Returned to Home after $((SECONDS - posted_at)) seconds."

posted_at=$SECONDS
post_notification 消息 match-again 再说一声你好
wait_for_target
adb shell am start -W -n "$package/.MainActivity"
while ((SECONDS - posted_at < 130)); do
    [[ "$(resumed)" == *"$package/.MainActivity"* ]]
    sleep 2
done
[[ "$(resumed)" == *"$package/.MainActivity"* ]]
echo 'Switching to a different app kept that app in the foreground after the timer expired.'

if ((android_api < 29)); then
    hierarchy=/sdcard/notification-launcher-window.xml
    adb shell uiautomator dump "$hierarchy"
    overlay_center=$(adb exec-out cat "$hierarchy" | python3 -c '
import re
import sys
import xml.etree.ElementTree as ET

resource = f"{sys.argv[1]}:id/overlay_settings"
button = next(node for node in ET.parse(sys.stdin).iter("node") if node.get("resource-id") == resource)
left, top, right, bottom = map(int, re.findall(r"\d+", button.get("bounds")))
print((left + right) // 2, (top + bottom) // 2)
' "$package")
    read -r overlay_x overlay_y <<< "$overlay_center"
    adb shell input tap "$overlay_x" "$overlay_y"
    overlay_screen='com.android.settings/.Settings$AppDrawOverlaySettingsActivity'
    for attempt in {1..15}; do
        if [[ "$(resumed)" == *"$overlay_screen"* ]]; then
            break
        fi
        sleep 1
    done
    [[ "$(resumed)" == *"$overlay_screen"* ]]
    echo 'The optional overlay button opened Android settings for the app.'

    adb shell cmd notification disallow_listener "$package/.TriggerService"
    for attempt in {1..15}; do
        if ! monitor_is_running; then
            break
        fi
        sleep 1
    done
    if monitor_is_running; then
        echo 'Foreground monitoring continued after notification access was revoked.' >&2
        exit 1
    fi
    echo 'Revoking notification access stopped foreground monitoring.'
fi
