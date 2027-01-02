---
id: b8fef603-0c5c-41e2-b7d7-ff63b4b2d43c
type: system-requirement
status: draft
title: Massenhaftes Löschen bestätigen lassen
requirement-type: functional
acceptance-criteria:
  - key: rw36
    text: Gegeben 1.000 abgeglichene Fotos, von denen 26 auf dem Handy gelöscht wurden, wenn der Abgleich endet, dann liegen alle 26 auf dem NAS an ihrem Platz, das Ergebnis nennt 26 offene Löschungen, und ein neues Foto wurde trotzdem übertragen.
  - key: wxnw
    text: Gegeben 3 abgeglichene Fotos, die alle auf dem Handy gelöscht wurden, wenn der Abgleich endet, dann liegen alle 3 auf dem NAS an ihrem Platz, und das Ergebnis nennt 3 offene Löschungen.
  - key: rqx4
    text: Gegeben offene Löschungen, wenn der Nutzer zustimmt und der nächste Abgleich endet, dann liegen diese Dateien im Papierkorb der App.
  - key: fg0d
    text: Gegeben offene Löschungen, wenn der Nutzer sie ablehnt und zwei weitere Abgleiche enden, dann liegen diese Dateien auf der anderen Seite an ihrem Platz.
  - key: pf2d
    text: Gegeben ein auf dem Handy umbenannter Ordner mit 30 abgeglichenen Fotos, wenn der Abgleich endet, dann liegen alle 30 auf dem NAS unter dem neuen Ordnernamen und nicht mehr unter dem alten, ohne dass der Nutzer zustimmen musste.
packages:
  - { id: 352c18ee-3725-432c-bfe4-cb0dc4249315, version: n2:41eaf512427d5aa6, title: Löschungen auf Wunsch }
verification-method: test
refines:
  - { id: 334de7ad-e8c1-4609-85d0-03df1983063f, version: n2:53a866743e8966f9, title: Fotos zwischen Handy und NAS synchronisieren }
based-on:
  - { id: 397026d0-021a-49e4-a6c7-9e88c886880c, version: n2:4b0eaff71d66bdb0, title: Löschungen auf Wunsch über einen Papierkorb übertragen }
---

Die App muss vor dem Übertragen von Löschungen die Zustimmung des Nutzers einholen, wenn sie je Ordnerpaar innerhalb von 24 Stunden mehr als 25 Dateien oder mehr als 10 % der abgeglichenen Dateien, mindestens aber mehr als 4, betreffen oder wenn eine Seite des Ordnerpaars keine Dateien mehr enthält. Dateien, deren Inhalt an anderer Stelle abgeglichen ist, zählen nicht als gelöscht.
