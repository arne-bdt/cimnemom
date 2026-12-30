---
original: "59877bc97ddd"
---

# Transformatoren und Spannungsregelung

Eine Leitung verbindet zwei Orte mit derselben Spannung. Ein Transformator verbindet zwei Spannungsebenen. Außerdem hält er die Spannung im richtigen Bereich, denn sein Übersetzungsverhältnis lässt sich im laufenden Betrieb ändern.

Nehmen wir einen: `FT42_T401` in Norrås. Er verbindet 400 kV mit 130 kV.

## Auf die Seiten kommt es an {#the-ends-do-the-work}

<cim-example src="transformer-ends.rq"></cim-example>

Ein `cim:PowerTransformer` ist fast leer. Er hat einen Namen und einen Ort. Die elektrischen Werte gehören zu seinen **Seiten** (ends): Für jede Wicklung gibt es ein `cim:PowerTransformerEnd`. Jede Seite hat ihr eigenes Terminal, und darüber ist der Transformator mit dem Netz verbunden. Ein Dreiwicklungstransformator hat einfach drei Seiten.

Seite 1 ist die Seite mit der höchsten Spannung. Der Wert `ratedU` ist die Bemessungsspannung, also die Spannung, für die die Wicklung gebaut wurde. Auf Seite 2 sind das 135 kV, obwohl der Knoten zum 130-kV-Netz gehört. Das Übersetzungsverhältnis ergibt sich aus den Bemessungsspannungen der beiden Seiten und nicht aus den Nennspannungen der Knoten.

Nun zu `x`: 2,67 Ω auf Seite 1 und 0 auf Seite 2. Der zweite Wert fehlt nicht. Bei zwei Wicklungen steht die Impedanz des gesamten Transformators auf Seite 1, von der Oberspannungsseite aus gesehen. Ein Programm, das nur Seite 2 liest, glaubt, der Transformator habe gar keine Impedanz.

## Der Stufenschalter {#the-tap-changer}

Manche Wicklungen haben nicht nur an ihren Enden Anschlüsse, sondern auch an mehreren Stellen dazwischen. Diese Anschlüsse heißen **Anzapfungen**. Je nachdem, welche gerade benutzt wird, zählen mehr oder weniger Windungen. Das Gerät, das zwischen ihnen umschaltet, ist der **Stufenschalter**, auch Stufensteller genannt (englisch *tap changer*). Mit jeder Stufe ändert sich das Übersetzungsverhältnis ein wenig:

<cim-example src="tap-positions.rq"></cim-example>

In Svedala haben nur 11 Transformatoren einen Stufenschalter. Was man über ihn wissen muss, verteilt sich wieder auf drei Profile:

| Profil | Was es sagt |
|---|---|
| EQ | Welche Stufen es gibt, welche die Neutralstellung ist und wie viel eine Stufe ändert |
| SSH | Die Stufe, die wir vor der Berechnung annehmen |
| SV | Die Stufe, die die Berechnung ergeben hat |

In der Neutralstellung gelten die Bemessungsspannungen unverändert. Mit jeder Stufe darüber oder darunter ändert sich die Spannung *der Seite, an der der Stufenschalter sitzt*, um `stepVoltageIncrement` Prozent. `FT42_T401` steht 12 Stufen unter der Neutralstellung, bei 1 % pro Stufe. Der Faktor ist also 0,88.

**Rechnen wir nach.** Der 400-kV-Knoten in Norrås hat 446,3 kV. Auf der anderen Seite erwarten wir also ungefähr:

446,3 · (135 · 0,88) / 400 = 132,6 kV

In SV stehen 132,571 kV. Das Übersetzungsverhältnis haben wir also richtig verstanden.

::: warning Auf welcher Seite sitzt der Stufenschalter?
Das verrät die Spalte `end` (Seite). `FT42_T401` hat seine Anzapfungen auf Seite 2, eine niedrigere Stufe ergibt dort also eine niedrigere Spannung. `ST5_T1` hat sie auf Seite 1. Dort ergibt eine niedrigere Stufe eine *höhere* Spannung auf Seite 2. Wer die beiden verwechselt, regelt die Spannung in die falsche Richtung.
:::

## Wer regelt die Spannung? {#who-controls-the-voltage}

Niemand möchte den Stufenschalter von Hand verstellen. Das übernimmt eine Regelung, `cim:TapChangerControl`. Sie hat einen Sollwert und beobachtet ein Terminal. Bei einem Stufenschalter gehört zum Sollwert immer ein Band, denn er kann nur ganze Stufen schalten. Bei einem Sollwert von 100 kV und einem Totband von 2 kV ist alles von 99 bis 101 kV in Ordnung.

Erreicht jede Regelung ihren Sollwert?

<cim-example src="voltage-targets.rq"></cim-example>

Fünf von zehn nicht. Die vier großen Transformatoren sollen alle ungefähr 130 kV halten und landen bei mehr als 132 kV. Ist die Berechnung falsch?

Die Antwort steht in der Tabelle mit den Stufenstellungen. Diese vier stehen auf Stufe 1, und 1 ist die niedrigste Stufe. Die Regelung hat getan, was sie konnte. Die Spannung im 400-kV-Netz ist in diesem Moment so hoch, dass die Stufen nicht ausreichen. Für die Netzführung ist das ein wertvoller Hinweis: Nicht der Transformator ist das Problem, sondern die Spannung im 400-kV-Netz.

`ST6_T1` ist ein anderer Fall. Er verfehlt sein Band nur um 0,04 kV und hat noch freie Stufen. Warum das Programm dort aufgehört hat, sagen die Daten nicht.

::: tip Zum Ausprobieren
`cim:TapChangerControl` ist eine besondere Art von `cim:RegulatingControl`. Generatoren und Kompensationsanlagen verwenden die allgemeine Klasse. Schreiben Sie `cim:RegulatingControl` in das erste Muster und entfernen Sie die Zeile mit `targetDeadband` und die beiden Zeilen mit `BIND`. Streichen Sie auch `?band` und `?result` aus der Abfrage. Zwei Zeilen haben einen Sollwert von 0, an einem Knoten mit mehr als 400 kV. Was regeln sie? Das sagt die Eigenschaft `cim:RegulatingControl.mode` in EQ. Um die Generatoren in dieser Liste geht es [auf der nächsten Seite](./generators).
:::

Eine Regelung kann auch ausgeschaltet sein. Das steht in `cim:RegulatingControl.enabled` in SSH. Die Abfrage oben fragt nur nach eingeschalteten Regelungen, deshalb fehlt `XT201-T1` in der Tabelle mit den Sollwerten. Bevor man sich über eine Spannung wundert, lohnt ein Blick auf diesen Wert.

*Quelle: Klassen und Eigenschaften der Vokabulare von CGMES 3.0 (IEC 61970-600-2). Vorzeichen und Einheit jedes Werts stehen im [Wörterbuch](./dictionary).*

Weiter: [Generatoren und ihre Spannung](./generators)
