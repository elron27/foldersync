#!/bin/bash
# Startet zwei Samba-Server als Ersatz für das NAS, nur auf localhost und mit Wegwerf-Konto:
# einen mit freiwilliger und einen mit vorgeschriebener Signatur, beide mit demselben Datenordner.
# Aufruf als root: start.sh <Arbeitsordner> <Port> <Port mit Signaturpflicht>
set -euo pipefail
BASIS=$1; WER=${SUDO_USER:-$(id -un)}
install -d -o "$WER" "$BASIS/daten"
id messtest >/dev/null 2>&1 || useradd -M -s /usr/sbin/nologin messtest

starte() { # Name Port Signatur
  local ort="$BASIS/$1" port=$2
  mkdir -p "$ort"/{privat,lauf}
  cat > "$ort/smb.conf" <<CONF
[global]
  server role = standalone server
  smb ports = $port
  bind interfaces only = yes
  interfaces = lo
  server min protocol = SMB2
  server max protocol = SMB3
  server signing = $3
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
[test]
  path = $BASIS/daten
  read only = no
  force user = $WER
CONF
  printf 'nur-fuer-tests\nnur-fuer-tests\n' | smbpasswd -c "$ort/smb.conf" -a -s messtest
  smbd -D -s "$ort/smb.conf"
  for _ in $(seq 50); do
    (echo > "/dev/tcp/127.0.0.1/$port") 2>/dev/null && { echo "Samba läuft auf Port $port (Signatur: $3)"; return; }
    sleep 0.1
  done
  echo "Samba startet nicht" >&2; exit 1
}
starte frei "$2" auto
starte signiert "$3" mandatory
