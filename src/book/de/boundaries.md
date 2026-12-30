---
original: "765407553b05"
---

# Die Grenze zwischen zwei Netzen

Eine Kuppelleitung beginnt in Svedala und endet in Belgovia. Wem gehört der Punkt in der Mitte? Erfindet jede Seite ihren eigenen Punkt, hat die Leitung eine Lücke, die niemand sieht. Entscheidet eine Seite allein, muss die andere jeder Änderung hinterherlaufen.

Die Antwort von CGMES ist ein kleines zusätzliches Modell, die **Boundary** (Netzgrenze). Beide Seiten einigen sich darauf, und beide verweisen darauf.

```
Svedala                 boundary                Belgovia
line ── terminal ──►  common node  ◄── terminal ── line
```

## Was steht darin? {#what-is-in-it}

Sehr wenig, und das ist Absicht. Svedala hat zwei Boundaries, eine für jeden Nachbarn:

<cim-example src="boundary-points.rq"></cim-example>

Drei Klassen machen die Arbeit:

- `cim:ConnectivityNode` ist der elektrische Punkt. Hier schließen die Leitungen beider Seiten an.
- `nc:BoundaryPoint`, der Grenzpunkt, sagt, dass dieser Knoten etwas Besonderes ist. Er nennt den Ort auf jeder Seite.
- `nc:BoundaryPointBorder` fasst die Punkte zusammen und nennt die beiden Parteien.

## Woran erkennt man eine Boundary? {#how-do-you-recognise-a-boundary}

Lange Zeit war das einfach. Eine Boundary hatte ihr eigenes Profil. Hier sind die Header dieser beiden Dateien:

<cim-example src="boundary-headers.rq"></cim-example>

Am Schlüsselwort `BD` erkennt man, dass das eine Boundary ist. Am Profil erkennt man es nicht, denn die Regeln haben sich im Lauf der Zeit geändert:

| Version | Profil einer Boundary | Schlüsselwort des Profils |
|---|---|---|
| CGMES 2.4.15 | Equipment Boundary und Topology Boundary | EQBD und TPBD |
| CGMES 3.0, erste Ausgabe | Equipment Boundary | EQBD |
| CGMES 3.0 mit der Boundary-Spezifikation von 2024 | Core Equipment, dasselbe Profil wie für ein Netz. Equipment Boundary gilt nur noch für den Übergang. | EQ |

Das Profil beantwortet also die Frage „Welche Wörter stehen in der Datei?“ und nicht mehr „Wofür ist die Datei da?“. Die zweite Frage beantwortet das Schlüsselwort im neueren Header. ENTSO-E nennt genau dieses Beispiel: Eine Boundary und ein Netz können dasselbe Profil verwenden, und verschiedene Schlüsselwörter halten sie auseinander. Ein alter Header hat kein solches Schlüsselwort. Dann muss man es aus einer anderen Quelle wissen.

::: warning Der Inhalt ist kein Beweis
Ein Netzmodell kann die Grenzpunkte wiederholen, die es verwendet. „Es enthält Grenzpunkte“ bedeutet also nicht „Es ist eine Boundary“.
:::

Dieses Buch gibt Boundaries eigene Graphnamen. So verwechselt keine Abfrage sie mit einem Netz, egal welches Profil die Datei nennt:

| Graph | Inhalt |
|---|---|
| `cgmes:model:EQ` | Die Betriebsmittel des Netzes Svedala |
| `cgmes:boundary:EQ` | Alle Boundaries von Svedala zusammen |
| `cgmes:boundary-header:EQ` | Ihre Header |

Svedala hat zwei Boundary-Dateien, aber die Abfragen sehen einen einzigen Graphen. Dieselbe Abfrage funktioniert also für ein Netz mit einem Nachbarn und für eines mit zehn. Welcher Punkt zu welcher Grenze gehört, sagt weiterhin die Klasse `nc:BoundaryPointBorder`.

::: tip Nach der Klasse suchen, nicht nach dem Namen
Ältere Boundaries kennzeichnen ihre Punkte mit `eu:BoundaryPoint`. Die neueren verwenden `nc:BoundaryPoint`, aus einem anderen Namensraum. Findet eine Abfrage keine Grenzpunkte, sollte man zuerst das Präfix ansehen.
:::

## Ein Modell mit Löchern {#a-model-with-holes}

Die Spalte `needs` (braucht) bei den Headern zeigt noch eine weitere Datei: die **gemeinsamen Daten** (common data). Sie enthält Dinge, die allen gehören, zum Beispiel die Standardspannungen und die Regionen. Alle Parteien einigen sich darauf, und niemand ändert sie allein.

Die gemeinsamen Daten haben dasselbe Problem wie eine Boundary. Ihre Datei verwendet das Profil Core Equipment und sieht deshalb wie ein Netz aus. In diesem Buch stehen sie in den Graphen `cgmes:common:EQ` und `cgmes:common-header:EQ`.

::: warning In älteren Boundaries stecken die gemeinsamen Daten
Die eigene Datei ist eine Regel der neueren ENTSO-E-Spezifikation und funktioniert mit CGMES 3.0. In älteren Daten stehen die Standardspannungen und die Regionen in der Boundary. Ist `cgmes:common:EQ` leer, sucht man sie in `cgmes:boundary:EQ`.
:::

In den neueren Dateien dürfen die gemeinsamen Daten nicht in der Boundary stehen. Sonst hat jede Grenze ihre eigene Vorstellung von 380 kV.

Die Betriebsmittel von Svedala sind also ohne die anderen Dateien nicht vollständig. Wie oft verweisen sie auf sie?

<cim-example src="boundary-references.rq"></cim-example>

Zuerst zu den Boundaries. Svedala hat sieben Kuppelleitungen. Am Ende jeder Leitung gibt es außerdem eine Einspeisung, die den Nachbarn ersetzt. Das sind 14 Betriebsmittel, und alle verwenden einen Knoten und einen Container aus einer Boundary.

Ohne die Boundary führen diese 14 Terminals ins Leere. Ohne die gemeinsamen Daten kennt keine Leitung ihre Spannung. **Erst die Boundaries und die gemeinsamen Daten laden, dann über das Modell urteilen.**

## Sind alle da? {#does-everybody-show-up}

Jetzt kommt das Netz von Belgovia dazu. Wer hat an welchem Grenzpunkt eine Leitung?

<cim-example src="boundary-sides.rq"></cim-example>

- Die drei Punkte mit `Bouchala` sind in Ordnung. Von jeder Seite kommt eine Leitung an.
- Die vier Punkte mit `Parila` haben nur eine Leitung aus Svedala. Das ist die Grenze zu Espheim, und das Modell von Espheim hat uns niemand gegeben. In einem echten Prozess fragt man jetzt danach.
- `Madgar4-Leyva1` hat gar keine Leitung. Die Boundary kennt einen Punkt, den keines der beiden Modelle verwendet.

Für sich allein ist jede Datei richtig. Nur eine Prüfung über alle Modelle hinweg findet die Lücken.

::: tip Zum Ausprobieren
Entfernen Sie das Wort `OPTIONAL` samt seinen geschweiften Klammern und behalten Sie die Zeilen darin. Wie viele Zeilen bleiben übrig? Und warum ist diese Fassung der Abfrage gefährlich?
:::

## Eine Leitung, zwei Hälften {#one-line-two-halves}

Jede Seite beschreibt ihre eigene Hälfte einer Kuppelleitung. Die vollständige Leitung steht in keiner Datei. Man bekommt sie nur über den gemeinsamen Knoten:

<cim-example src="tie-lines.rq"></cim-example>

Die beiden Hälften liegen in Reihe, also addieren sich die Reaktanzen. Die Variable `?voltage` kommt in beiden Netzen und in den gemeinsamen Daten vor. Eine Zeile erscheint nur, wenn beide Seiten dieselbe Standardspannung verwenden. Das klappt, weil keine Seite ihre eigene Kopie von „380 kV“ hat.

::: tip Zum Ausprobieren
Teilen Sie `?x1` durch `?km1` und `?x2` durch `?km2`. Bei welcher Leitung haben beide Hälften denselben Wert pro Kilometer?
:::

## Gut zu wissen {#good-to-know}

- **Der Identifikator des Knotens ist ein Versprechen.** Ändert er sich, müssen sich auch alle Netze an dieser Grenze ändern. Zuerst einigt man sich auf eine neue Version der Boundary.
- **Eine Datei pro Grenze** ist praktisch. Eine Änderung zwischen Svedala und Espheim berührt Belgovia dann nicht.
- **Eine Kopie kann richtig sein.** Liegt die Grenze innerhalb eines Umspannwerks, können beide Netze die gemeinsamen Objekte der Boundary wiederholen. Sie müssen dieselben Identifikatoren behalten. Das Programm, das die Netze zusammenführt, muss sie erkennen. Dasselbe gilt für die gemeinsamen Daten, und dort hat immer die gemeinsame Datei recht.
- **Auch Boundaries haben Fehler.** Sobald wir SHACL kennen, [prüfen wir die Grenze](./validity#the-border-needs-a-check-too) und finden einen.

*Quellen: ENTSO-E Boundary and Common Data Exchange Specification, Version 1.0.0; ENTSO-E Metadata for Dataset and Distribution Specification, Version 2.4.0; die Vokabulare von CGMES 3.0.*

Weiter: [Nachbarn: mehrere Netze zusammenführen](./assembly)
