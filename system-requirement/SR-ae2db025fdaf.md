---
id: 3e04c4e8-059d-4d43-8ef2-ae2db025fdaf
type: system-requirement
status: draft
title: Übertragungsgeschwindigkeit erreichen
requirement-type: performance
acceptance-criteria:
  - key: s4pm
    text: Gegeben dieselben Testfotos, deren Anzahl und Datenmenge der Messversuch festlegt, dasselbe Handy, derselbe Ort, dasselbe WLAN und eingeschaltete Prüfung der Kopie, wenn beide Apps sie nacheinander je dreimal in einen leeren Ordner auf dem NAS übertragen, dann ist der Median der Dauer einschließlich der Prüfung höchstens so lang wie bei FolderSync.
  - key: jcyz
    text: Gegeben dieselben großen Videos mit zusammen mindestens 1 GB, dasselbe Handy, derselbe Ort, dasselbe WLAN und eingeschaltete Prüfung der Kopie, wenn beide Apps sie nacheinander je dreimal in einen leeren Ordner auf dem NAS übertragen, dann ist der Median der Dauer einschließlich der Prüfung höchstens so lang wie bei FolderSync.
packages:
  - { id: 5bc145d5-7591-4a6f-940d-e60fd3d62762, version: n2:307f936bbe60b508, title: "Stufe 1: Handy zum NAS" }
verification-method: test
refines:
  - { id: 334de7ad-e8c1-4609-85d0-03df1983063f, version: n2:53a866743e8966f9, title: Fotos zwischen Handy und NAS synchronisieren }
  - { id: 0bc6c5ff-9a10-476d-b0db-a5dc023cc684, version: n2:f64c9df7fd62a727, title: Schneller Abgleich }
---

Die App muss Fotos und Videos mindestens so schnell zum NAS übertragen wie FolderSync am selben Ort, im selben WLAN und mit denselben Testdateien. Das gilt getrennt für viele Fotos und für große Videos. Bei der eigenen App zählt die Prüfung der Kopie durch Zurücklesen zur Dauer.

Der Vergleichsmaßstab ist ein Vorschlag, am Gerät zu bestätigen. Offen: Zielwerte in MB/s sowie Anzahl und Datenmenge der Testfotos. Beides legt ein Messversuch am Gerät fest.
