---
id: 27a60535-4281-4eb3-9205-ca6abb093c09
type: system-requirement
status: draft
title: Bei Konflikten beide Fassungen behalten
requirement-type: functional
acceptance-criteria:
  - key: mb1x
    text: Gegeben ein Ordnerpaar mit der Richtung „in beide Richtungen“ ohne geändertes Konfliktverhalten und eine auf beiden Seiten geänderte Datei, wenn der Abgleich endet, dann sind beide Fassungen bytegleich erhalten.
  - key: bbwy
    text: Gegeben ein Abgleich mit einem Konflikt, wenn der Nutzer das Sync-Protokoll öffnet, dann nennt es die Datei und wie der Konflikt behandelt wurde.
  - key: g4v9
    text: Gegeben ein Ordnerpaar mit einem vom Nutzer gewählten anderen Konfliktverhalten, wenn ein Konflikt auftritt, dann behandelt die App die Datei nach diesem Verhalten und nennt sie im Sync-Protokoll.
verification-method: test
refines:
  - { id: fed6dab5-fd5b-4eff-8da5-e66b205b13c9, version: n2:4b8f6170b7523cc9, title: Gleicher Funktionsumfang wie FolderSync für Android }
packages:
  - { id: 324a679e-ff10-4689-aa25-0dd807cdece3, version: n2:c16d584c4ee4e437, title: "Stufe 2: Beide Richtungen" }
based-on:
  - { id: bce35dd8-987d-481c-a5d4-88832295218c, version: n2:ce44820ad8b641d6, title: "Abgleich in beide Richtungen, in zwei Stufen" }
---

Die App muss bei einem Konflikt beide Fassungen der Datei behalten und den Konflikt melden, solange der Nutzer für das Ordnerpaar kein anderes Verhalten gewählt hat. Ein Konflikt liegt vor, wenn dieselbe Datei seit dem letzten Abgleich auf dem Handy und auf dem NAS geändert wurde.

Offen: welche anderen Verhaltensweisen zur Wahl stehen und wie die zweite Fassung benannt wird. In der bisher genutzten App gewinnt bei den Fotos die Datei auf dem NAS.
