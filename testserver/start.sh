#!/bin/bash
# Startet Samba-Server als Ersatz für das NAS, nur auf localhost und mit Wegwerf-Konto "messtest".
# Aufruf als root: start.sh <Arbeitsordner> <erster Port>
#   Port +0  frei          SMB 2 bis 3, Signatur freiwillig. Freigaben: test, nurlesen, voll (kleines Dateisystem)
#   Port +1  verschluesselt  SMB 3, Verschlüsselung und Signatur vorgeschrieben
#   Port +2  smb2          höchstens SMB 2.1
#   Port +3  smb1          nur SMB 1
# LAUSCHE=alle öffnet die Server für einen Emulator auf demselben Rechner.
set -euo pipefail
BASIS=$1; PORT=$2; WER=${SUDO_USER:-$(id -un)}
install -d -o "$WER" "$BASIS"/{daten,nurlesen,voll}
mountpoint -q "$BASIS/voll" || mount -t tmpfs -o "size=6m,uid=$(id -u "$WER"),mode=755" tmpfs "$BASIS/voll"
id messtest >/dev/null 2>&1 || useradd -M -s /usr/sbin/nologin messtest
GRENZE=$'bind interfaces only = yes\n  interfaces = lo'; [ "${LAUSCHE:-}" = alle ] && GRENZE=""

starte() { # Name Port weitere Einstellungen
  local ort="$BASIS/server-$1" port=$2
  mkdir -p "$ort"/{privat,lauf}
  cat > "$ort/smb.conf" <<CONF
[global]
  server role = standalone server
  smb ports = $port
  $GRENZE
  $3
  disable spoolss = yes
  load printers = no
  private dir = $ort/privat
  lock directory = $ort/lauf
  state directory = $ort/lauf
  cache directory = $ort/lauf
  pid directory = $ort/lauf
  ncalrpc dir = $ort/lauf/ncalrpc
  log file = $ort/lauf/log
  passdb backend = tdbsam:$ort/privat/passdb.tdb
  force user = $WER
[test]
  path = $BASIS/daten
  read only = no
[nurlesen]
  path = $BASIS/nurlesen
  read only = yes
[voll]
  path = $BASIS/voll
  read only = no
CONF
  printf 'nur-fuer-tests\nnur-fuer-tests\n' | smbpasswd -c "$ort/smb.conf" -a -s messtest >/dev/null
  smbd -D -s "$ort/smb.conf"
  for _ in $(seq 50); do
    (echo > "/dev/tcp/127.0.0.1/$port") 2>/dev/null && { echo "Samba $1 läuft auf Port $port"; return; }
    sleep 0.1
  done
  echo "Samba $1 startet nicht" >&2; exit 1
}
starte frei "$PORT" $'server min protocol = SMB2\n  server max protocol = SMB3'
starte verschluesselt "$((PORT+1))" $'server min protocol = SMB3\n  server signing = mandatory\n  server smb encrypt = required'
starte smb2 "$((PORT+2))" $'server min protocol = SMB2\n  server max protocol = SMB2_10\n  server signing = mandatory'
starte smb1 "$((PORT+3))" $'server min protocol = NT1\n  server max protocol = NT1'
