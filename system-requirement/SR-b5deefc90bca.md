---
id: b0ba27c1-e84a-4214-a4e2-b5deefc90bca
type: system-requirement
status: draft
title: Höchstens einen Abgleich je Ordnerpaar gleichzeitig ausführen
requirement-type: functional
acceptance-criteria:
  - key: ktkf
    text: Gegeben ein laufender Abgleich eines Ordnerpaars, wenn für dasselbe Ordnerpaar ein Abgleich nach Zeitplan oder von Hand beginnen soll, dann startet kein zweiter.
  - key: k07q
    text: Gegeben ein Abgleich, dessen Prozess beendet wurde, wenn der Nutzer die App öffnet und den Abgleich erneut startet, dann läuft er.
packages:
  - { id: 5bc145d5-7591-4a6f-940d-e60fd3d62762, version: n2:307f936bbe60b508, title: "Stufe 1: Handy zum NAS" }
verification-method: test
refines:
  - { id: 334de7ad-e8c1-4609-85d0-03df1983063f, version: n2:53a866743e8966f9, title: Fotos zwischen Handy und NAS synchronisieren }
---

Die App darf für jedes Ordnerpaar höchstens einen Abgleich gleichzeitig ausführen. Eine nach einem Absturz verbliebene Sperre darf den nächsten Abgleich nicht verhindern.
