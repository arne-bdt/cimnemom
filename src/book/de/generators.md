---
original: "87db06a33f04"
---

# Generatoren und ihre Spannung

Ein Generator hat zwei Aufgaben. Er liefert Megawatt, und er hält die Spannung an seinem Anschluss. CIM beschreibt die beiden Aufgaben mit verschiedenen Objekten, und ein drittes Objekt nennt den Sollwert.

## Ein Generator, zwei Objekte {#one-generator-two-objects}

| Objekt | Welche Frage es beantwortet | Beispiel für einen Wert |
|---|---|---|
| `cim:GeneratingUnit` | Woher kommt die Leistung, und wie viel ist möglich? | `maxOperatingP` |
| `cim:SynchronousMachine` | Was ist an das Netz angeschlossen? Sie hat das Terminal. | `ratedS`, `minQ`, `maxQ` |

Für jede Energiequelle gibt es eine Klasse von Erzeugungseinheiten: Wasserkraft, Wärmekraft, Kernkraft, Wind und Sonne. Eine Erzeugungseinheit kann mehr als eine Maschine haben. Deshalb sind die beiden getrennt.

Das sind die Maschinen von Svedala, die in Betrieb sind:

<cim-example src="generating-units.rq"></cim-example>

Eine Maschine hat keine Erzeugungseinheit. Ist das ein Fehler? Nein. `DALBO_G1` hat den Typ `condenser` und ist damit ein rotierender Phasenschieber: Die Maschine dreht sich ohne Turbine, liefert keine Megawatt und stützt nur die Spannung. Wer Generatoren nur über ihre Erzeugungseinheiten sucht, übersieht sie.

## Wer hält die Spannung? {#who-holds-the-voltage}

Die Arbeit macht die Maschine, aber der Sollwert steht in einem eigenen Objekt, der Regelung `cim:RegulatingControl`:

```
machine ──► regulating control ──► terminal
            target 18.7 kV         here we measure
```

Die Pfeile sind Assoziationen, und gemessen wird am Terminal. So können sich mehrere Maschinen eine Regelung teilen, und das Terminal kann an einem anderen Ort liegen als die Maschine. Hier sind die beiden Maschinen in Norrsele:

<cim-example src="machine-controls.rq"></cim-example>

Für eine Funktion gibt es zwei Ein-Aus-Werte, beide in SSH. `?takesPart` („macht mit“) ist `cim:RegulatingCondEq.controlEnabled`: Nimmt diese Maschine teil? `?enabled` ist `cim:RegulatingControl.enabled`: Ist die Regelung überhaupt eingeschaltet? Eine Maschine regelt die Spannung nur, wenn **beide** Ja sagen. Die Regelung von `NORRSELE_G2` ist ausgeschaltet, obwohl die Maschine Ja sagt. Ein Programm, das nur einen der beiden Werte liest, liegt falsch.

## Ein Sollwert ist nur ein Wunsch {#a-target-is-only-a-wish}

Eine Maschine hält die Spannung mit Blindleistung. Um die Spannung anzuheben, liefert sie mehr. Um sie zu senken, nimmt sie welche aus dem Netz auf. Beides hat eine Grenze, `maxQ` und `minQ`. Was sagt die Berechnung?

<cim-example src="reactive-limits.rq"></cim-example>

Vergleichen Sie `?supplied` (geliefert) mit `?minQ`:

- **Gut, 14 Maschinen.** Sie liegen zwischen ihren Grenzen und haben genau die Sollspannung.
- **Zu hoch, 14 Maschinen.** Jede von ihnen steht an ihrer unteren Grenze. Sie kann nicht mehr Blindleistung aufnehmen, und manche Maschinen dürfen gar keine aufnehmen. Die Spannung bleibt also zu hoch. Das passt zu den [sehr hohen Spannungen](./power-flow#start-with-the-voltages) im 400-kV-Netz.
- **Zu niedrig, 5 Maschinen.** Auch sie stehen an der unteren Grenze, und das ergibt keinen Sinn. Ihre Spannung ist zu niedrig, also müssten sie mehr liefern, und sie haben viel Spielraum. Die Berechnung hat einen Zustand akzeptiert, den ein echter Regler verlassen würde.

Keine dieser Zeilen enthält einen ungültigen Wert. Das Problem sieht man erst, wenn Sollwert, Ergebnis und Grenze nebeneinanderstehen.

::: warning Achtung, Vorzeichen
SSH und SV zählen Blindleistung als [Fluss in das Betriebsmittel](./numbers#the-sign-is-a-direction). Die Grenzen zählen andersherum, als Leistung, die die Maschine liefert. Deshalb dreht die Abfrage das Vorzeichen von `q` um, bevor man vergleicht.
:::

::: tip Zum Ausprobieren
Schreiben Sie im SSH-Teil `?control cim:RegulatingControl.enabled false .` unter die Zeile mit `inService`. Eine Maschine bleibt übrig. Sie hat immer noch genau ihren Sollwert, obwohl ihre Regelung ausgeschaltet ist. Hat das Programm, das dieses Ergebnis berechnet hat, beide Ein-Aus-Werte beachtet?
:::

## Fallen {#traps}

- **Zuerst auf `inService` achten.** Sechs Maschinen sind außer Betrieb. Fünf davon haben einen Sollwert von 0,001 kV, und zwei haben in SSH noch eine Leistung, zusammen 400 MW. Wer die Erzeugung ohne diese Prüfung addiert, zählt Leistung mit, die niemand erzeugt.
- **Ein Totband gehört nur zu Stufen.** Wenn `cim:RegulatingControl.discrete` falsch ist, wie bei allen Maschinen hier, gilt `targetDeadband` nicht. [Stufenschalter](./transformers#who-controls-the-voltage) brauchen es.
- **Eine Einspeisung ist kein Generator.** Die Ersatzeinspeisungen (`cim:EquivalentInjection`) an der [Grenze](./assembly) ersetzen die Nachbarn. In Svedala haben sie eine feste Leistung und regeln keine Spannung.

*Quellen: Beschreibungen in den Vokabularen von CGMES 3.0 aus der [ENTSO-E Application Profiles Library](https://github.com/entsoe/CGMES-AP) (IEC 61970-600-2) und deren Regeln für das Vorzeichen der Blindleistungsgrenzen. ENTSO-E Quality of CGMES Datasets and Calculations, Version 4.1.4, zu den beiden Ein-Aus-Werten einer Regelung.*

Weiter: [Das Ergebnis einer Lastflussberechnung lesen](./power-flow)
