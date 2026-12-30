---
original: "4033d24048c2"
---

# Die Grenze zwischen zwei Netzen

Eine Kuppelleitung beginnt in Svedala und endet in Belgovia. Wem gehört der Punkt in der Mitte? Wenn jede Seite ihren eigenen Punkt erfindet, hat die Leitung eine Lücke, die niemand sieht. Wenn eine Seite allein entscheidet, läuft die andere jeder Änderung hinterher.

CGMES löst das mit einem kleinen zusätzlichen Modell, der **Boundary** (Netzgrenze). Beide Seiten haben sich darauf geeinigt, und beide verweisen darauf.

```
Svedala                       Boundary                      Belgovia
Leitung ── Terminal ──►  gemeinsamer Knoten  ◄── Terminal ── Leitung
```

## Was steht darin? {#what-is-in-it}

Sehr wenig, und das ist Absicht. Svedala hat zwei Boundaries, eine für jeden Nachbarn:

<cim-example src="boundary-points.rq"></cim-example>

Auf drei Klassen kommt es an:

- `cim:ConnectivityNode` ist der elektrische Punkt. Hier schließen die Leitungen beider Seiten an.
- `nc:BoundaryPoint`, der Grenzpunkt, sagt, dass dieser Knoten etwas Besonderes ist. Er nennt den Ort auf beiden Seiten.
- `nc:BoundaryPointBorder` fasst die Punkte zusammen und nennt die beiden Parteien.

## Woran erkennt man eine Boundary? {#how-do-you-recognise-a-boundary}

Lange Zeit war das einfach: Eine Boundary hatte ihr eigenes Profil. Und heute? Hier sind die Header der beiden Dateien:

<cim-example src="boundary-headers.rq"></cim-example>

Dass Sie Boundaries vor sich haben, verrät das Schlüsselwort `BD`. Auf das Profil ist kein Verlass, denn die Regeln dafür haben sich mit der Zeit geändert:

| Version | Profil einer Boundary | Schlüsselwort des Profils |
|---|---|---|
| CGMES 2.4.15 | Equipment Boundary und Topology Boundary | EQBD und TPBD |
| CGMES 3.0, erste Ausgabe | Equipment Boundary | EQBD |
| CGMES 3.0 mit der Boundary-Spezifikation von 2024 | Core Equipment, dasselbe Profil wie für ein Netz. Equipment Boundary gilt nur noch für den Übergang. | EQ |

Am Profil erkennen Sie also, welche Wörter in der Datei stehen, aber nicht mehr, wofür die Datei da ist. Das sagt erst das Schlüsselwort im neueren Header. ENTSO-E nennt genau dieses Beispiel: Eine Boundary und ein Netz können dasselbe Profil verwenden, und nur am Schlüsselwort lassen sie sich unterscheiden. In einem alten Header fehlt es. Dann müssen Sie anderswo erfahren, was in der Datei steckt.

::: warning Der Inhalt ist kein Beweis
Ein Netzmodell kann die Grenzpunkte wiederholen, die es verwendet. „Es enthält Grenzpunkte“ bedeutet also nicht „Es ist eine Boundary“.
:::

In diesem Buch haben Boundaries eigene Graphnamen. So kann keine Abfrage sie mit einem Netz verwechseln, egal welches Profil in der Datei steht:

| Graph | Inhalt |
|---|---|
| `cgmes:model:EQ` | Die Betriebsmittel des Netzes Svedala |
| `cgmes:boundary:EQ` | Alle Boundaries von Svedala zusammen |
| `cgmes:boundary-header:EQ` | Ihre Header |

Svedala hat zwei Boundary-Dateien, aber die Abfragen sehen einen einzigen Graphen. Dieselbe Abfrage funktioniert also für ein Netz mit einem Nachbarn und für eines mit zehn. Welcher Punkt zu welcher Grenze gehört, sagt weiterhin die Klasse `nc:BoundaryPointBorder`.

::: tip Nach der Klasse suchen, nicht nach dem Namen
Ältere Boundaries kennzeichnen ihre Punkte mit `eu:BoundaryPoint`. Die neueren verwenden `nc:BoundaryPoint`, aus einem anderen Namensraum. Findet Ihre Abfrage keine Grenzpunkte, prüfen Sie zuerst das Präfix.
:::

## Ein Modell mit Löchern {#a-model-with-holes}

Die Spalte `needs` (braucht) in der Tabelle mit den Headern zeigt noch eine weitere Datei: die **gemeinsamen Daten** (common data). Darin steht, was allen gehört, zum Beispiel die Standardspannungen und die Regionen. Alle Parteien einigen sich darauf, und niemand ändert etwas im Alleingang.

Auch hier täuscht das Profil: Die Datei verwendet Core Equipment und sieht deshalb wie ein Netz aus. In diesem Buch stehen die gemeinsamen Daten in den Graphen `cgmes:common:EQ` und `cgmes:common-header:EQ`.

::: warning In älteren Boundaries stecken die gemeinsamen Daten
Erst die neuere ENTSO-E-Spezifikation verlangt eine eigene Datei für die gemeinsamen Daten. Mit CGMES 3.0 kann man sie verwenden. In älteren Daten stehen die Standardspannungen und die Regionen noch in der Boundary. Ist `cgmes:common:EQ` leer, suchen Sie also in `cgmes:boundary:EQ`.
:::

In den neueren Dateien haben die gemeinsamen Daten in der Boundary nichts mehr zu suchen. Sonst hätte jede Grenze ihre eigene Vorstellung von 380 kV.

Die Betriebsmittel von Svedala allein sind also ein Modell mit Löchern. Wie viele Verweise führen in die anderen Dateien?

<cim-example src="boundary-references.rq"></cim-example>

Zuerst zu den Boundaries. Svedala hat sieben Kuppelleitungen, und am Ende jeder Leitung sitzt eine Einspeisung, die den Nachbarn vertritt. Das sind zusammen 14 Betriebsmittel, und alle verwenden einen Knoten und einen Container aus einer Boundary.

Ohne die Boundary führen 14 Terminals ins Leere. Ohne die gemeinsamen Daten kennt keine Leitung ihre Spannung. **Laden Sie erst die Boundaries und die gemeinsamen Daten, und urteilen Sie dann über das Modell.**

## Sind alle da? {#does-everybody-show-up}

Jetzt kommt das Netz von Belgovia dazu. Wer hat an welchem Grenzpunkt eine Leitung?

<cim-example src="boundary-sides.rq"></cim-example>

- Die drei Punkte mit `Bouchala` sind in Ordnung. Von jeder Seite kommt eine Leitung an.
- Die vier Punkte mit `Parila` haben nur eine Leitung aus Svedala. Das ist die Grenze zu Espheim, und das Modell von Espheim hat uns niemand gegeben. Im echten Betrieb würde man jetzt nachfragen.
- `Madgar4-Leyva1` hat gar keine Leitung. Die Boundary kennt einen Punkt, den keines der beiden Modelle verwendet.

Für sich allein ist jede Datei richtig. Nur eine Prüfung über alle Modelle hinweg findet die Lücken.

::: tip Zum Ausprobieren
Entfernen Sie das Wort `OPTIONAL` samt seinen geschweiften Klammern, aber behalten Sie die Zeilen dazwischen. Wie viele Zeilen bleiben übrig? Und warum ist diese Fassung der Abfrage gefährlich?
:::

## Eine Leitung, zwei Hälften {#one-line-two-halves}

Jede Seite beschreibt ihre eigene Hälfte einer Kuppelleitung. Die vollständige Leitung steht in keiner Datei. Man bekommt sie nur über den gemeinsamen Knoten:

<cim-example src="tie-lines.rq"></cim-example>

Die beiden Hälften liegen in Reihe, also addieren sich die Reaktanzen. Die Variable `?voltage` kommt in beiden Netzen und in den gemeinsamen Daten vor. Eine Zeile erscheint nur, wenn beide Seiten dieselbe Standardspannung verwenden. Das klappt, weil keine Seite ihre eigene Kopie von „380 kV“ hat.

::: tip Zum Ausprobieren
Teilen Sie `?x1` durch `?km1` und `?x2` durch `?km2`. Bei welcher Leitung haben beide Hälften denselben Wert pro Kilometer?
:::

## Gut zu wissen {#good-to-know}

- **Der Identifikator des Knotens ist ein Versprechen.** Ändert er sich, müssen alle Netze an dieser Grenze mitziehen. Einigen Sie sich also zuerst auf eine neue Version der Boundary.
- **Die Version im Header ist nur ein Hinweis.** Nicht alle setzen eine neue Boundary am selben Tag ein. Beim Zusammenführen gilt [eine offizielle Version](./assembly#the-boundary-is-an-exception) für alle Modelle, auch wenn ein Header noch eine ältere nennt.
- **Eine Datei pro Grenze** ist praktisch. Eine Änderung zwischen Svedala und Espheim berührt Belgovia dann nicht.
- **Eine Kopie muss kein Fehler sein.** Liegt die Grenze innerhalb eines Umspannwerks, können beide Netze die gemeinsamen Objekte der Boundary wiederholen. Die Identifikatoren müssen dabei gleich bleiben, und das Programm, das die Netze zusammenführt, muss die Kopien erkennen. Dasselbe gilt für die gemeinsamen Daten. Weicht dort eine Kopie ab, hat immer die gemeinsame Datei recht.
- **Auch Boundaries haben Fehler.** Sobald wir SHACL kennen, [prüfen wir die Grenze](./validity#the-border-needs-a-check-too) und finden einen.

*Quellen: ENTSO-E Boundary and Common Data Exchange Specification, Version 1.0.0; ENTSO-E Metadata for Dataset and Distribution Specification, Version 2.4.0; die Vokabulare von CGMES 3.0.*

Weiter: [Nachbarn: mehrere Netze zusammenführen](./assembly)
