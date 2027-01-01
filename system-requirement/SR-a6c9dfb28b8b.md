---
id: 11e8ed86-0ee8-477c-bf1d-a6c9dfb28b8b
type: system-requirement
status: draft
title: Ordnerpaare aus Handy-Ordner und NAS-Ordner anlegen
requirement-type: functional
acceptance-criteria:
  - key: d3s6
    text: Gegeben ein angelegtes NAS-Konto, wenn der Nutzer zwei Ordnerpaare mit verschiedenen Ordnern speichert, dann stehen beide mit ihren Ordnern in der Liste der Ordnerpaare.
  - key: wyn9
    text: Gegeben ein gespeichertes Ordnerpaar, wenn die App beendet und neu gestartet wird, dann ist das Ordnerpaar unverändert vorhanden.
  - key: zg2d
    text: Gegeben ein Ordnerpaar und ein neues Foto in einem Unterordner der zweiten Ebene, wenn der Abgleich endet, dann liegt das Foto auf dem NAS im gleichnamigen Unterordner.
  - key: dh3c
    text: Gegeben ein abgeglichenes Ordnerpaar, wenn der Nutzer das Ordnerpaar löscht, dann sind alle Dateien auf dem Handy und auf dem NAS unverändert vorhanden.
verification-method: test
refines:
  - { id: 334de7ad-e8c1-4609-85d0-03df1983063f, version: n2:53a866743e8966f9, title: Fotos zwischen Handy und NAS synchronisieren }
packages:
  - { id: 5bc145d5-7591-4a6f-940d-e60fd3d62762, version: n2:307f936bbe60b508, title: "Stufe 1: Handy zum NAS" }
---

Die App muss dem Nutzer ermöglichen, mehrere Ordnerpaare aus je einem frei wählbaren Ordner auf dem Handy und einem frei wählbaren Ordner auf dem NAS, jeweils samt Unterordnern, zu verwalten.
