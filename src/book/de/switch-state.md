---
original: "9c3dce452b9c"
---

# Ist der Schalter offen?

Eine einfache Frage. CGMES hat drei Antworten.

| Eigenschaft | Profil | Bedeutung |
|---|---|---|
| `cim:Switch.normalOpen` | EQ | Der Schaltzustand an einem normalen Tag |
| `cim:Switch.open` | SSH | Der Schaltzustand, den wir für diesen Zeitpunkt annehmen |
| `cim:SvSwitch.open` | SV | Der Schaltzustand im berechneten Ergebnis |

Wir gehen nach Storfors im Norden, wo ein großer Wasserkraftgenerator in zwei Leitungen einspeist.

<StorforsDiagram />

Hier sind die drei Antworten für jeden Schalter:

<cim-example src="three-positions.rq"></cim-example>

## Lesen wie ein Detektiv {#read-it-like-a-detective}

Vier Schalter sind offen. Wo liegen sie im Schaltbild? Es sind alle Wege zur unteren Sammelschiene, C130. Diese Sammelschiene ist also abgetrennt. Kaputt ist nichts. Die Station kann mit einer Sammelschiene arbeiten, und die andere ist frei, vielleicht für eine Instandhaltung.

Die Normalstellung dieser vier ist *geschlossen*. Wer nur `normalOpen` liest, glaubt, dass beide Sammelschienen in Betrieb sind.

Der berechnete Schaltzustand stimmt überall mit dem angenommenen überein. Das soll auch so sein. Eine Berechnung geht von den angenommenen Schaltzuständen aus, und eine Abweichung bräuchte eine gute Erklärung.

::: tip Zum Ausprobieren
Ändern Sie `"STORFORS_1_AT131"` in `"HAMMARVATT_5_ST3"`. Welchen Schaltzustand haben die Schalter in unserem Heimat-Umspannwerk?
:::

## Ein normaler Tag? {#a-normal-day}

Verwendet Svedala diesen Unterschied zwischen „normal“ und „jetzt“ absichtlich? Zählen wir die Kombinationen:

<cim-example src="normal-positions.rq"></cim-example>

Kein einziger Schalter ist normalerweise offen, aber 432 sind es jetzt. In einem echten Netz sind manche Schalter jahrelang offen, und ihre Normalstellung sollte das auch sagen. Hier hat wahrscheinlich nie jemand den Wert sorgfältig ausgefüllt, sondern überall `false` eingetragen. Die Daten sind gültig. Man lernt nur nicht viel daraus.

Das ist ein nützlicher Reflex: Bevor man einer Eigenschaft vertraut, zählt man ihre Werte.

## Was ein fehlender Wert anrichtet {#what-a-missing-value-does}

In Svedala hat jeder Schalter alle drei Werte. So freundlich werden Ihre Daten nicht sein. Fehlt ein Schaltzustand, heißt das nicht „geschlossen“. Es heißt auch nicht „offen“. Es heißt, dass uns niemand etwas gesagt hat.

Es ist verlockend, die Lücke zu füllen:

```sparql
BIND (COALESCE(?assumed, ?normal) AS ?position)
```

`COALESCE` nimmt den ersten Wert, den es gibt. Die Zeile ist kurz und praktisch, und sie versteckt das Problem. Eine Annahme sieht jetzt wie eine Tatsache aus. Wenn es ohne Ersatzwert nicht geht, sollte eine zusätzliche Spalte darauf hinweisen.

Auch bei Filtern gibt es eine Falle. `FILTER (?assumed != true)` behält die Zeilen ohne Wert nicht. Ein Vergleich mit einem fehlenden Wert ist weder wahr noch falsch. Er ist ein Fehler, und `FILTER` verwirft die Zeile. Wer fehlende Werte finden will, muss nach ihnen fragen: `FILTER (!BOUND(?assumed))`.

## Weitere Fallen {#more-traps}

- `cim:SvSwitch` ist kein Schalter. Es ist ein eigenes Objekt, das mit `cim:SvSwitch.Switch` auf einen Schalter verweist.
- `cim:ACDCTerminal.connected` klingt auch nach einem Schaltzustand. Das Vokabular von CGMES sagt, dass man damit nicht entscheiden darf, ob ein Schalter leitet.
- `cim:Equipment.inService false` bedeutet, dass Berechnungen das Betriebsmittel so behandeln, als wäre es nicht im Modell, egal wie der Schalter steht. In Svedala gilt das für 46 geschlossene Schalter. Auf der nächsten Seite werden sie wichtig.

*Quelle: Beschreibungen in den Vokabularen von CGMES 3.0 für Core Equipment, Steady State Hypothesis und State Variables (IEC 61970-600-2).*

Weiter: [Ein Gang durch das Netz](./topology)
