#!/bin/sh
# Runs the app's network client against the real backend with a fake Tuya. Switches nothing real.
set -e
root=$(cd "$(dirname "$0")/.." && pwd)
addr=127.0.0.1:${PORT:-18090}
if curl -s -o /dev/null "http://$addr/"; then echo "Something is already using $addr. Set PORT to a free one."; exit 1; fi
tmp=$(mktemp -d)
(cd "$root/backend" && go test -c -o "$tmp/server.test" .)
NESTLE_IT_ADDR=$addr "$tmp/server.test" -test.run TestIntegrationServer -test.timeout 10m &
server=$!
trap 'kill $server 2>/dev/null; rm -rf "$tmp"' EXIT
i=0
until curl -s -o /dev/null "http://$addr/"; do
  i=$((i + 1))
  [ $i -lt 50 ] || { echo "The test server did not start"; exit 1; }
  sleep 0.2
done
cd "$root/android"
NESTLE_IT_URL=http://$addr/ ./gradlew :app:testDebugUnitTest --tests '*IntegrationTest' --rerun
