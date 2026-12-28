#!/bin/sh
# One-command setup over adb. Installs Coconut Voice Search and turns on everything it needs.
#
#   ./scripts/setup.sh [path/to/app-release.apk]
#
# With no APK path it only configures an already-installed app.
# Requires adb connected to the TV (Developer options > USB or Wireless debugging).
set -e
PKG=io.github.adrianmihalko.coconutvoicesearch
A11Y=$PKG/dev.homenetwork.localvoice.TextInjectionService
RECOGNIZER=$PKG/dev.homenetwork.localvoice.LocalRecognitionService

adb get-state >/dev/null 2>&1 || { echo "No device: connect adb to the TV first."; exit 1; }

if [ -n "$1" ]; then
  echo "Installing $1"
  adb install -r "$1"
fi

echo "Allowing microphone"
adb shell pm grant $PKG android.permission.RECORD_AUDIO

echo "Turning on accessibility (mic button + typing)"
current=$(adb shell settings get secure enabled_accessibility_services | tr -d '\r')
case "$current" in
  *"$A11Y"*) ;;
  ""|null) adb shell settings put secure enabled_accessibility_services "$A11Y" ;;
  *) adb shell settings put secure enabled_accessibility_services "$current:$A11Y" ;;
esac
adb shell settings put secure accessibility_enabled 1

echo "Setting Coconut Voice Search as the system speech recognizer"
adb shell settings put secure voice_recognition_service $RECOGNIZER

echo "Done. Open Coconut Voice Search from the app list to check status and try it."
