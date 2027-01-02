# AGENT.md – Welches Modell für welche Aufgabe

Faustregel: Gibt es im Repo schon ein Vorbild, das der Thread nachahmen kann, reicht das mittlere Modell. Muss das Vorbild erst entstehen, das starke.

Stufen: klein = Haiku, mittel = Sonnet (Standard), stark = Opus, stärkstes = jedes Modell über Opus (nur mit Freigabe des Besitzers).

| Aufgabentyp | Modell | Aufwand | Hochstufen, wenn ... |
|---|---|---|---|
| Plan abhaken, Listen, Links, Tippfehler | klein | low | mehr als eine Datei inhaltlich oder Tests rot |
| Handrecherche nach festem Muster | mittel | medium | Quellen widersprechen und eine neue Regel nötig wird |
| Weitere Region/Variante im bekannten Format | mittel | medium | Quelle sieht anders aus als die Fixtures |
| Kleine UI-Korrektur nach Vorgabe | mittel | medium | Layout oder Design-Richtung betroffen |
| Bugfix mit klarer Fehlermeldung | mittel | medium | Ursache nach dem ersten Versuch unklar |
| Neuer Parser/neues Format, Nutzungsfragen | stark | high | – |
| Neue Funktion mit Datenmodell/Migration/Architektur | stark | high | – |
| Recherche mit Empfehlung (Recht, Datenschutz, neue Regionen) | stark | medium | – |
| Blindspot-Pass, Plan, Anforderungen ableiten | stark | medium | – |
| UI-Entwürfe, Design-Prüfung | stark | medium | – |
| Bug mit unklarer Ursache im Dauerbetrieb | stark | high | – |
| Koordinator | stark | medium | – |
| Großer Umbau über viele Module oder zweimal gescheitert | stärkstes | high | nur auf Wort des Besitzers |

Anwendung:
1. Der Koordinator schreibt in jeden Auftrag eine Zeile "Modell: ..., Aufwand: ...".
2. Thread startet mit dem genannten Modell bzw. vermerkt das Modell in der Checkliste.
3. Hochstufen statt durchkämpfen; mitten in der Aufgabe nicht herunterstufen.
4. Das stärkste Modell nur mit Freigabe (doppelt so teuer wie das starke).
5. Prüfregeln gelten für alle Modelle gleich. Bei kleinen und mittleren Modellen wird das Fertig-Kriterium besonders genau genannt.
6. Jeder PR-Text nennt "Modell: ...". Nach etwa vier Wochen wertet ein Thread aus, ob Nachbesserungen bei einem Modell häufiger sind, und passt die Tabelle an.
7. Standardmodell in den Projekteinstellungen: das mittlere (wenn etwa die Hälfte der Aufgaben Routine ist, spart das grob ein Fünftel bis ein Viertel; Schätzung).
8. Recherche mit dem starken Modell (Opus), Aufwand medium, Subagenten ebenso. Ein stärkeres Modell nur mit Freigabe (Regel des Besitzers).
