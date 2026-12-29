#!/bin/sh
# Run this yourself on the Mac. Tap "Access token" in Nestle's Settings first.
set -e
here=$(cd "$(dirname "$0")" && pwd)
adb=${ADB:-/opt/homebrew/share/android-commandlinetools/platform-tools/adb}
token=$(sed -n 's/^NESTLE_TOKEN=//p' "$here/../.env")
case $token in
  ''|*[!A-Za-z0-9]*) echo "NESTLE_TOKEN in backend/.env is missing or has unexpected characters"; exit 1 ;;
esac
"$adb" shell dumpsys window | grep mCurrentFocus | grep -q app.nestle.home/ || { echo "Open Nestle on the tablet first"; exit 1; }
"$adb" shell input text "$token"
echo "Typed. Tap Done, then Save connection."
