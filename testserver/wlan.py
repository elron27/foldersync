#!/usr/bin/env python3
"""Zwischenstation, die ein WLAN nachahmt: wlan.py <Port> <Zielport> <Laufzeit hin und zurück in ms> <MB/s je Richtung> [halb]
Mit "halb" teilen sich beide Richtungen die Bandbreite, wie bei einem echten WLAN."""
import queue, socket, sys, threading, time

port, ziel, rtt, tempo = int(sys.argv[1]), int(sys.argv[2]), float(sys.argv[3]) / 1000, float(sys.argv[4]) * 1e6
takt = {"hin": [0.0, threading.Lock()], "her": [0.0, threading.Lock()]}  # Bandbreite gilt für alle Verbindungen zusammen
if "halb" in sys.argv[5:]: takt["her"] = takt["hin"]

def leite(von, nach, richtung):
    q = queue.Queue(maxsize=256)
    def sende():
        while (x := q.get()) is not None:
            wann, daten = x
            if (w := wann - time.monotonic()) > 0: time.sleep(w)
            try: nach.sendall(daten)
            except OSError: break
        try: nach.shutdown(socket.SHUT_WR)
        except OSError: pass
    threading.Thread(target=sende, daemon=True).start()
    try:
        while daten := von.recv(65536):
            stand = takt[richtung]
            with stand[1]:
                stand[0] = frei = max(stand[0], time.monotonic()) + len(daten) / tempo
            q.put((frei + rtt / 2, daten))
    except OSError: pass
    q.put(None)

s = socket.create_server(("127.0.0.1", port))
while True:
    a, _ = s.accept()
    b = socket.create_connection(("127.0.0.1", ziel))
    for x in (a, b): x.setsockopt(socket.IPPROTO_TCP, socket.TCP_NODELAY, 1)
    threading.Thread(target=leite, args=(a, b, "hin"), daemon=True).start()
    threading.Thread(target=leite, args=(b, a, "her"), daemon=True).start()
