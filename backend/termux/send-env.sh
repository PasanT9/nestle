#!/bin/sh
# Run this yourself on the computer: copies backend/.env into Termux over USB and starts the backend.
set -e
here=$(cd "$(dirname "$0")" && pwd)
. "$here/common.sh"
env_file="$here/../.env"
[ -s "$env_file" ] || { echo "No $env_file"; exit 1; }
open_termux
# The tablet side of "adb reverse" answers on Wi-Fi too, so the file is only given to a
# request that knows this one-off random path, which travels over USB.
nonce=$(openssl rand -hex 16)
"$adb" reverse tcp:8766 tcp:8766 >/dev/null
trap '"$adb" reverse --remove tcp:8766' EXIT
python3 -I -c '
import sys, time, http.server
data = open(sys.argv[1], "rb").read()
path = "/" + sys.argv[2]
done = []
class H(http.server.BaseHTTPRequestHandler):
    timeout = 10
    def do_GET(self):
        if self.path != path: return self.send_error(404)
        self.send_response(200)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)
        done.append(1)
    def log_message(self, *a): pass
s = http.server.ThreadingHTTPServer(("127.0.0.1", 8766), H)
s.timeout = 1
end = time.time() + 60
while not done:
    if time.time() > end: sys.exit("The tablet did not fetch the file")
    s.handle_request()
s.server_close()
' "$env_file" "$nonce" &
server=$!
sleep 1
type_in_termux "mkdir -p ~/nestle && cd ~/nestle && curl -sfo .env 127.0.0.1:8766/$nonce && chmod 600 .env && (pkill -f boot/nestle$; pkill -f nestle-backend$; sleep 1; nohup sh ~/.termux/boot/nestle >/dev/null 2>&1 &)"
wait $server
echo "Copied. The backend is starting on the tablet."
