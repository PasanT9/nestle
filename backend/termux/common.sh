# Shared by the scripts here. Set ADB if adb is not on your PATH.
adb=${ADB:-$(command -v adb || echo /opt/homebrew/share/android-commandlinetools/platform-tools/adb)}

open_termux() {
  "$adb" shell am start -W -n com.termux/.app.TermuxActivity >/dev/null
  sleep 3
}

# Types a command into Termux and presses Enter, but only while Termux is on screen.
type_in_termux() {
  "$adb" shell dumpsys window | grep mCurrentFocus | grep -q com.termux/ || { echo "Unlock the tablet and try again"; exit 1; }
  "$adb" shell "input text '$(printf '%s' "$1" | sed 's/ /%s/g')'"
  "$adb" shell input keyevent 66
}
