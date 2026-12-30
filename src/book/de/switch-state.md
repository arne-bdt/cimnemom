---
original: "d5e91c9f4857"
---

# Ist der Schalter offen?

Eine einfache Frage, und CGMES hat gleich drei Antworten darauf.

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

Vier Schalter sind offen. Suchen Sie sie im Schaltbild: Über diese vier führen alle Wege zur unteren Sammelschiene, C130. Sie ist also vom Rest getrennt. Kaputt ist nichts. Die Station kommt mit einer Sammelschiene aus. Die andere ist abgeschaltet, vielleicht für eine Instandhaltung.

Die Normalstellung dieser vier ist *geschlossen*. Wer nur `normalOpen` liest, glaubt also, dass beide Sammelschienen in Betrieb sind.

Der berechnete Schaltzustand stimmt überall mit dem angenommenen überein. So soll es auch sein, denn eine Berechnung geht von den angenommenen Schaltzuständen aus. Für eine Abweichung müsste es schon eine gute Erklärung geben.

::: tip Zum Ausprobieren
Ändern Sie `"STORFORS_1_AT131"` in `"HAMMARVATT_5_ST3"`. Welchen Schaltzustand haben die Schalter in unserem Heimat-Umspannwerk?
:::

## Ein normaler Tag? {#a-normal-day}

Steckt in Svedala hinter dem Unterschied zwischen „normal“ und „jetzt“ eine Absicht? Zählen wir die Kombinationen:

<cim-example src="normal-positions.rq"></cim-example>

Laut Normalstellung ist kein einziger Schalter offen, jetzt sind es aber 432. In einem echten Netz sind manche Schalter jahrelang offen, und dann sollte das auch ihre Normalstellung sein. Hier hat sich wahrscheinlich nie jemand die Mühe gemacht, den Wert sorgfältig auszufüllen, und deshalb steht überall `false`. Gültig sind die Daten trotzdem. Man lernt nur nicht viel daraus.

Gewöhnen Sie sich deshalb an: Bevor Sie einer Eigenschaft vertrauen, zählen Sie ihre Werte.

## Was ein fehlender Wert anrichtet {#what-a-missing-value-does}

In Svedala hat jeder Schalter alle drei Werte. So brav werden Ihre eigenen Daten nicht sein. Fehlt ein Schaltzustand, heißt das weder „geschlossen“ noch „offen“. Es heißt nur, dass uns niemand etwas gesagt hat.

Es ist verlockend, die Lücke einfach zu füllen:

```sparql
BIND (COALESCE(?assumed, ?normal) AS ?position)
```

`COALESCE` nimmt den ersten Wert, den es gibt. Die Zeile ist kurz und praktisch, aber sie versteckt das Problem: Eine Annahme sieht jetzt aus wie eine Tatsache. Wenn es ohne Ersatzwert nicht geht, weisen Sie in einer zusätzlichen Spalte darauf hin.

Auch Filter haben ihre Tücken. Bei `FILTER (?assumed != true)` fallen die Zeilen ohne Wert weg, denn ein Vergleich mit einem fehlenden Wert ist weder wahr noch falsch. Er ist ein Fehler, und dann verwirft `FILTER` die Zeile. Wer fehlende Werte finden will, muss ausdrücklich nach ihnen fragen: `FILTER (!BOUND(?assumed))`.

## Weitere Fallen {#more-traps}

- `cim:SvSwitch` ist kein Schalter, sondern ein eigenes Objekt, das mit `cim:SvSwitch.Switch` auf einen Schalter verweist.
- `cim:ACDCTerminal.connected` klingt auch nach einem Schaltzustand. Laut dem Vokabular von CGMES darf man daran aber nicht ablesen, ob ein Schalter leitet.
- `cim:Equipment.inService false` bedeutet, dass Berechnungen so tun, als gäbe es das Betriebsmittel nicht, egal wie der Schalter steht. In Svedala gilt das für 46 geschlossene Schalter. Merken Sie sich diese Schalter für die nächste Seite.

*Quelle: Beschreibungen in den Vokabularen von CGMES 3.0 für Core Equipment, Steady State Hypothesis und State Variables (IEC 61970-600-2).*

Weiter: [Ein Gang durch das Netz](./topology)
