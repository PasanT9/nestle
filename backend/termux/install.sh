#!/data/data/com.termux/files/usr/bin/sh
# Builds the backend inside Termux. $1 is the address the Mac serves the source from.
set -e
trap 'curl -s "$1/finished-$?" >/dev/null' EXIT
export DEBIAN_FRONTEND=noninteractive
apt-get update
apt-get -y -o Dpkg::Options::=--force-confold upgrade
apt-get -y -o Dpkg::Options::=--force-confold install golang
mkdir -p "$HOME/nestle/src" "$HOME/.termux/boot"
cd "$HOME/nestle/src"
curl -sSf "$1/src.tar" | tar x
go version
go build -o "$HOME/nestle/nestle-backend" .
curl -sSf -o "$HOME/.termux/boot/nestle" "$1/start.sh"
chmod 700 "$HOME/.termux/boot/nestle"
# Restart a running backend; the loop in start.sh picks up the new build.
pkill -f '^\./nestle-backend$' || true
