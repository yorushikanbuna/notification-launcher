#!/usr/bin/env bash
set -euo pipefail

package=com.yorushikanbuna.notificationlauncher
target=com.android.settings
image='system-images;android-36;google_apis;x86_64'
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
# The Pixel 6 profile reserves more user data space than this test needs.
config="$ANDROID_AVD_HOME/notification-test.avd/config.ini"
sed -i '/^disk\.dataPartition\.size[[:space:]]*=/d' "$config"
printf '\ndisk.dataPartition.size=2G\n' >> "$config"
adb start-server
"$ANDROID_HOME/emulator/emulator" -avd notification-test -no-window -no-snapshot \
    -no-audio -no-boot-anim -gpu swiftshader_indirect > "$emulator_log" 2>&1 &
emulator_pid=$!

cleanup() {
    if [[ "$1" != 0 ]]; then
        tail -80 "$emulator_log"
        if [[ "$(adb get-state 2>/dev/null)" == device ]]; then
            timeout 10s adb shell dumpsys activity activities | tail -80 || true
            timeout 10s adb logcat -d -s AndroidRuntime ActivityTaskManager NotificationLauncher | tail -80 || true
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

adb shell input keyevent KEYCODE_WAKEUP
adb shell wm dismiss-keyguard
adb install app/build/outputs/apk/debug/app-debug.apk

# Supply the rule directly because adb's notification sender has no launcher icon.
adb shell "run-as $package mkdir -p shared_prefs"
adb shell -T "run-as $package sh -c 'cat > shared_prefs/rule.xml'" <<EOF
<?xml version='1.0' encoding='utf-8' standalone='yes' ?>
<map>
    <string name="source">com.android.shell</string>
    <string name="keyword">你好</string>
    <string name="target">$target</string>
    <boolean name="enabled" value="true" />
</map>
EOF
adb shell appops set "$package" SYSTEM_ALERT_WINDOW allow
adb shell cmd notification allow_listener "$package/.TriggerService"
adb shell am start -W -n "$package/.MainActivity"

resumed() {
    adb shell dumpsys activity activities | awk '/topResumedActivity/ { print }'
}

for attempt in {1..15}; do
    if [[ "$(resumed)" == *"$package/.MainActivity"* ]]; then
        break
    fi
    sleep 1
done
[[ "$(resumed)" == *"$package/.MainActivity"* ]]
adb exec-out screencap -p > "$RUNNER_TEMP/notification-launcher.png"
adb shell input keyevent KEYCODE_HOME

for attempt in {1..15}; do
    if [[ "$(resumed)" != *"$package/"* && -n "$(resumed)" ]]; then
        break
    fi
    sleep 1
done
home=$(resumed)
[[ -n "$home" && "$home" != *"$package/"* && "$home" != *"$target/"* ]]

adb shell cmd notification post -t 你好 no-match 普通消息
for attempt in {1..5}; do
    [[ "$(resumed)" == "$home" ]]
    sleep 1
done
echo 'Keyword in the title only did not open the target app.'

adb shell cmd notification post -t 消息 match 对方说你好
for attempt in {1..20}; do
    if [[ "$(resumed)" == *"$target/"* ]]; then
        echo 'A matching notification opened the target app from the background.'
        exit 0
    fi
    sleep 1
done
echo 'The matching notification did not open the target app.' >&2
exit 1
