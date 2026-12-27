#!/bin/sh
# Copyright (c) 2026 Multimedia Entertainment Hub LLC
# SPDX-License-Identifier: LicenseRef-Proprietary
#
# Runs the iOS app's UI tests on a simulator against a fresh development
# server (macOS, with Xcode and XcodeGen). Screenshots go to
# build/ios-screenshots/. Usage: tools/ios-ui-tests.sh ["iPhone 16"]
set -eu
cd "$(dirname "$0")/.."
device=${1:-iPhone 16}
server=http://127.0.0.1:8080

if curl -sf "$server/api/v1/health" >/dev/null; then
    echo "something already answers at $server; stop it first" >&2
    exit 1
fi
rm -rf server/build/dev-postgres-ui build/ios-ui.xcresult build/ios-screenshots
mkdir -p build
ETT_DEV_DB_DIR=build/dev-postgres-ui ETT_DEV_DB_PORT=54332 ./gradlew :server:runDev >build/ios-dev-server.log 2>&1 &
gradle=$!
trap 'kill "$gradle" 2>/dev/null || true' EXIT INT TERM

tries=0
until curl -sf "$server/api/v1/health" >/dev/null; do
    tries=$((tries + 1))
    if [ "$tries" -gt 90 ] || ! kill -0 "$gradle" 2>/dev/null; then
        echo "the development server did not start" >&2
        tail -n 40 build/ios-dev-server.log >&2
        exit 1
    fi
    sleep 2
done
signup() {
    curl -sf -o /dev/null -H 'Content-Type: application/json' "$server/api/v1/auth/signup" -d \
        "{\"email\":\"$1\",\"password\":\"parola-ios-1\",\"firstName\":\"$2\",\"lastName\":\"Pop\",\"phone\":\"0712345678\"}"
}
signup ana.ios@etimetable.test Ana
signup mihai.ios@etimetable.test Mihai
signup ioana.ios@etimetable.test Ioana
signup vlad.ios@etimetable.test Vlad
signup dana.ios@etimetable.test Dana
signup radu.ios@etimetable.test Radu
signup elena.ios@etimetable.test Elena

# what a test cannot do itself: it writes a file here and this tells the simulator
phone_dir=$(mktemp -d)
while sleep 1; do
    if [ -s "$phone_dir/appearance" ]; then
        xcrun simctl ui booted appearance "$(cat "$phone_dir/appearance")" || true
        rm -f "$phone_dir/appearance"
    fi
    if [ -s "$phone_dir/push.apns" ]; then
        mv "$phone_dir/push.apns" "$phone_dir/sent.apns"
        xcrun simctl push booted net.mehstudios.etimetable "$phone_dir/sent.apns" || true
    fi
done &
helper=$!
trap 'kill "$gradle" "$helper" 2>/dev/null || true; rm -rf "$phone_dir"' EXIT INT TERM

(cd iosApp && xcodegen generate)
status=0
TEST_RUNNER_PHONE_DIR="$phone_dir" xcodebuild test -project iosApp/iosApp.xcodeproj -scheme iosApp -configuration Debug \
    -destination "platform=iOS Simulator,name=$device" -derivedDataPath build/ios-derived \
    -resultBundlePath build/ios-ui.xcresult -quiet ARCHS=arm64 || status=$?
if [ -d build/ios-ui.xcresult ]; then
    xcrun xcresulttool export attachments --path build/ios-ui.xcresult --output-path build/ios-screenshots || true
fi
# to explain a failure: what the server did, and whether the app crashed
mkdir -p build/ios-screenshots
cp build/ios-dev-server.log "$HOME"/Library/Logs/DiagnosticReports/*.ips build/ios-screenshots/ 2>/dev/null || true
exit "$status"
