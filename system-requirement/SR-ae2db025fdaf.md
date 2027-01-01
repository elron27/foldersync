---
id: 3e04c4e8-059d-4d43-8ef2-ae2db025fdaf
type: system-requirement
status: draft
title: Übertragungsgeschwindigkeit erreichen
requirement-type: performance
acceptance-criteria:
  - key: s4pm
    text: Gegeben mindestens 80 Fotos mit zusammen mindestens 400 MB, ein Handy direkt neben dem WLAN-Router, ein NAS mit 1-Gbit-Anschluss am Router und eingeschaltete Prüfung der Kopie, wenn die App sie dreimal in einen leeren Ordner auf dem NAS überträgt, dann beträgt der Median mindestens 25 MB/s.
  - key: jcyz
    text: Gegeben große Videos mit zusammen mindestens 1 GB unter denselben Bedingungen und eingeschaltete Prüfung der Kopie, wenn die App sie dreimal in einen leeren Ordner auf dem NAS überträgt, dann beträgt der Median mindestens 25 MB/s.
  - key: t2n4
    text: Gegeben große Videos mit zusammen mindestens 1 GB unter denselben Bedingungen und abgeschaltete Prüfung der Kopie, wenn die App sie dreimal in einen leeren Ordner auf dem NAS überträgt, dann beträgt der Median mindestens 40 MB/s.
packages:
  - { id: 5bc145d5-7591-4a6f-940d-e60fd3d62762, version: n2:307f936bbe60b508, title: "Stufe 1: Handy zum NAS" }
verification-method: test
refines:
  - { id: 334de7ad-e8c1-4609-85d0-03df1983063f, version: n2:53a866743e8966f9, title: Fotos zwischen Handy und NAS synchronisieren }
  - { id: 0bc6c5ff-9a10-476d-b0db-a5dc023cc684, version: n2:f64c9df7fd62a727, title: Schneller Abgleich }
based-on:
  - { id: 6655af22-3c26-4021-85c9-ed04c56d32d1, version: n2:caf0c12d01160e0c, title: SMB mit Plattform-Signatur und mehreren Blöcken voraus }
---

Die App muss Fotos und Videos direkt neben dem WLAN-Router mit mindestens 25 MB/s zum NAS übertragen, einschließlich der Prüfung der Kopie durch Zurücklesen. Große Videos ohne diese Prüfung muss sie mit mindestens 40 MB/s übertragen. Die Geschwindigkeit ist die Datenmenge der Testdateien geteilt durch die Dauer vom Start bis zum Ende des Abgleichs.

Die Werte sind ein Vorschlag aus dem Messversuch vom 01.01.2027. Dort waren es mit Prüfung 27 bis 34 MB/s und bei Videos ohne Prüfung 58 bis 65 MB/s. Über einen WLAN-Repeater begrenzte das Funknetz auf 7 bis 13 MB/s, deshalb gilt der Zielwert nur neben dem Router. Auf einen gemessenen Vergleich mit der bisher genutzten App verzichtet der Besitzer.
