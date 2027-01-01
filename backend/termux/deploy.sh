#!/bin/sh
# Run on the computer with the tablet on USB and Termux installed: builds the backend inside
# Termux, or updates it and restarts it.
set -e
here=$(cd "$(dirname "$0")" && pwd)
. "$here/common.sh"
tmp=$(mktemp -d)
mkdir "$tmp/serve"
(cd "$here/.." && COPYFILE_DISABLE=1 tar cf "$tmp/serve/src.tar" go.mod ./*.go web)
cp "$here/start.sh" "$here/install.sh" "$tmp/serve/"
python3 -I -u -m http.server 8765 --bind 127.0.0.1 --directory "$tmp/serve" >"$tmp/log" 2>&1 &
server=$!
# Set before anything can fail: a leftover server would keep the port and break the next run.
trap '"$adb" reverse --remove tcp:8765 2>/dev/null; kill $server 2>/dev/null; rm -rf "$tmp"' EXIT
sleep 1
kill -0 $server 2>/dev/null || { echo "Port 8765 is already in use"; exit 1; }
"$adb" reverse tcp:8765 tcp:8765 >/dev/null
open_termux
type_in_termux "curl -so i.sh http://127.0.0.1:8765/install.sh && sh i.sh http://127.0.0.1:8765"
echo "Building on the tablet. This takes a few minutes the first time..."
i=0
until grep -q 'GET /finished-' "$tmp/log"; do
  i=$((i + 1))
  [ $i -lt 180 ] || { echo "No answer from Termux. Look at the tablet."; exit 1; }
  sleep 5
done
grep -q 'GET /finished-0' "$tmp/log" || { echo "The build failed. Look at the tablet."; exit 1; }
echo "Done. For a first install, now run send-env.sh."
