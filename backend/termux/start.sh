#!/data/data/com.termux/files/usr/bin/sh
# Runs the Nestle backend on the tablet, reachable only from the tablet itself.
cd "$HOME/nestle" || exit 1
[ -f .env ] || exit 1
# Match the command line: "pgrep -x" finds nothing on some tablets.
pgrep -f '^\./nestle-backend$' >/dev/null && exit 0
termux-wake-lock
while true; do
  set -a; . ./.env; set +a
  LISTEN_ADDR=127.0.0.1:8090 ./nestle-backend >>backend.log 2>&1
  sleep 10
done
