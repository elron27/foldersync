#!/usr/bin/env python3
"""Macht aus der Ausgabe von "am instrument -r" eine JUnit-Datei. Aufruf: junit.py <Ausgabe> <Ziel.xml>"""
import sys
import xml.etree.ElementTree as ET
from datetime import datetime, timezone

def lies(zeilen):
    """Liefert je beendetem Test (Klasse, Name, Code, Stapel)."""
    werte, feld = {}, None
    for z in zeilen:
        z = z.rstrip("\r\n")
        if z.startswith("INSTRUMENTATION_STATUS: "):
            feld, _, wert = z[len("INSTRUMENTATION_STATUS: "):].partition("=")
            werte[feld] = wert
        elif z.startswith("INSTRUMENTATION_STATUS_CODE: "):
            code = int(z.split(": ")[1])
            if code != 1 and "test" in werte:  # 1 heißt nur: hat begonnen
                yield werte.get("class", ""), werte["test"], code, werte.get("stack", "")
            werte, feld = {}, None
        elif z.startswith("INSTRUMENTATION_"):
            feld = None
        elif feld:
            werte[feld] += "\n" + z

faelle = list(lies(open(sys.argv[1], encoding="utf-8")))
rot = sum(c in (-1, -2) for _, _, c, _ in faelle)
aus = sum(c in (-3, -4) for _, _, c, _ in faelle)
suite = ET.Element("testsuite", name="Emulator", tests=str(len(faelle)), failures=str(rot), errors="0", skipped=str(aus),
                   timestamp=datetime.now(timezone.utc).isoformat(timespec="seconds"))
for klasse, name, code, stapel in faelle:
    fall = ET.SubElement(suite, "testcase", classname=klasse, name=name)
    if code != 0:
        ET.SubElement(fall, "skipped" if code in (-3, -4) else "failure").text = stapel
ET.indent(suite)
ET.ElementTree(suite).write(sys.argv[2], encoding="utf-8", xml_declaration=True)
