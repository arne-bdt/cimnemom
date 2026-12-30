---
original: "58a7d3400f1d"
---

# Transformatoren und Spannungsregelung

Eine Leitung verbindet zwei Orte mit derselben Spannung. Ein Transformator verbindet zwei Spannungen. Er ist auch das Werkzeug, das die Spannung im richtigen Bereich hält, denn ein Betreiber kann sein Übersetzungsverhältnis im laufenden Betrieb ändern.

Nehmen wir einen: `FT42_T401` in Norrås. Er verbindet 400 kV mit 130 kV.

## Die Arbeit machen die Seiten {#the-ends-do-the-work}

<cim-example src="transformer-ends.rq"></cim-example>

Ein `cim:PowerTransformer` ist fast leer. Er hat einen Namen und einen Ort. Die elektrischen Werte gehören zu seinen **Seiten** (ends), ein `cim:PowerTransformerEnd` für jede Wicklung. Jede Seite hat ihr eigenes Terminal, und darüber ist der Transformator mit dem Netz verbunden. Ein Dreiwicklungstransformator hat einfach drei Seiten.

Seite 1 ist die Seite mit der höchsten Spannung. Der Wert `ratedU` ist die Bemessungsspannung, also die Spannung, für die die Wicklung gebaut wurde. Auf Seite 2 sind das 135 kV, obwohl der Knoten zum 130-kV-Netz gehört. Das Übersetzungsverhältnis ergibt sich aus den beiden Zahlen der Seiten und nicht aus den Nennspannungen der Knoten.

Nun zu `x`: 2,67 Ω auf Seite 1 und 0 auf Seite 2. Der zweite Wert fehlt nicht. Bei zwei Wicklungen steht die Impedanz des gesamten Transformators auf Seite 1, von der Oberspannungsseite aus gesehen. Ein Programm, das nur Seite 2 nimmt, findet einen Transformator ganz ohne Impedanz.

## Der Stufenschalter {#the-tap-changer}

Manche Wicklungen haben Anzapfungen. Ein Stufenschalter (tap changer) wählt eine davon aus, und das Übersetzungsverhältnis ändert sich in kleinen Stufen:

<cim-example src="tap-positions.rq"></cim-example>

Nur 11 Transformatoren von Svedala haben einen. Die Fakten stehen wieder in drei Profilen:

| Profil | Was es sagt |
|---|---|
| EQ | Welche Stufen es gibt, welche die Neutralstellung ist und wie viel eine Stufe ändert |
| SSH | Die Stufe, die wir vor der Berechnung annehmen |
| SV | Die Stufe, die die Berechnung ergeben hat |

In der Neutralstellung stimmen die Bemessungsspannungen so, wie sie sind. Jede Stufe davon entfernt ändert die Spannung *ihrer eigenen Seite* um `stepVoltageIncrement`, in Prozent. `FT42_T401` steht 12 Stufen unter der Neutralstellung, mit 1 % pro Stufe. Der Faktor ist also 0,88.

**Rechnen wir nach.** Der 400-kV-Knoten in Norrås hat 446,3 kV. Die andere Seite muss ungefähr diese Spannung haben:

446,3 · (135 · 0,88) / 400 = 132,6 kV

Und SV sagt 132,571 kV. Damit ist klar, dass wir das Übersetzungsverhältnis richtig verstanden haben.

::: warning Auf welcher Seite sitzt der Stufenschalter?
Auf die Spalte `end` (Seite) kommt es an. `FT42_T401` hat seine Anzapfungen auf Seite 2, eine niedrigere Stufe ergibt dort also eine niedrigere Spannung. `ST5_T1` hat sie auf Seite 1. Dort ergibt eine niedrigere Stufe eine *höhere* Spannung auf Seite 2. Wer die beiden verwechselt, regelt die Spannung in die falsche Richtung.
:::

## Wer regelt die Spannung? {#who-controls-the-voltage}

Niemand möchte den Stufenschalter von Hand verstellen. Das übernimmt eine Regelung, `cim:TapChangerControl`. Sie hat einen Sollwert und beobachtet ein Terminal. Bei einem Stufenschalter gehört zum Sollwert immer ein Band, denn die Stufen sind nicht unendlich klein. Bei einem Sollwert von 100 kV und einem Totband von 2 kV ist alles von 99 bis 101 kV in Ordnung.

Erreicht jede Regelung ihren Sollwert?

<cim-example src="voltage-targets.rq"></cim-example>

Fünf von zehn nicht. Die vier großen Transformatoren wollen alle ungefähr 130 kV und bekommen mehr als 132 kV. Ist die Berechnung falsch?

Die Antwort steht in der Tabelle mit den Stufenstellungen. Diese vier stehen auf Stufe 1, und 1 ist die niedrigste Stufe. Die Regelung hat getan, was sie konnte. Die Spannung im 400-kV-Netz ist in diesem Moment so hoch, dass die Stufen nicht ausreichen. Das ist eine echte Nachricht für die Netzführung: Nicht der Transformator ist das Problem, sondern die Spannung im 400-kV-Netz.

`ST6_T1` ist ein anderer Fall. Er verfehlt sein Band nur um 0,04 kV und hat noch freie Stufen. Warum das Programm dort aufgehört hat, sagen die Daten nicht.

::: tip Zum Ausprobieren
`cim:TapChangerControl` ist eine besondere Art von `cim:RegulatingControl`. Generatoren und Kompensationsanlagen verwenden die allgemeine Klasse. Schreiben Sie `cim:RegulatingControl` in das erste Muster und entfernen Sie die Zeile mit `targetDeadband` und die beiden Zeilen mit `BIND`. Nehmen Sie auch `?band` und `?result` aus der Abfrage. Zwei Zeilen haben einen Sollwert von 0, an einem Knoten mit mehr als 400 kV. Was regeln sie? Das sagt die Eigenschaft `cim:RegulatingControl.mode` in EQ. Die Generatoren in dieser Liste bekommen [ihre eigene Seite](./generators).
:::

Eine Regelung kann auch ausgeschaltet sein. Das steht in `cim:RegulatingControl.enabled` in SSH, und die Abfrage oben fragt nur nach eingeschalteten Regelungen. Die eine, die in der Tabelle mit den Sollwerten fehlt, ist `XT201-T1`. Bevor man sich über eine Spannung wundert, lohnt ein Blick auf diesen Wert.

*Quelle: Klassen und Eigenschaften der Vokabulare von CGMES 3.0 (IEC 61970-600-2). Vorzeichen und Einheit jedes Werts stehen im [Wörterbuch](./dictionary).*

Weiter: [Generatoren und ihre Spannung](./generators)
