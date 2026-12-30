---
original: "ce586991c2dc"
---

# Terminals und Knoten

Eine Leitung kennt ihre Nachbarn nicht. Ein Leistungsschalter weiß nicht, welche Leitung er schützt. Woher weiß ein Modell dann, was verbunden ist?

Denken Sie an Stecker und Steckdosenleisten.

- Jedes Betriebsmittel hat **Terminals**. Das sind die Stecker. Ein Leistungsschalter hat zwei, eine Leitung hat zwei, eine Last hat einen.
- Ein **Verbindungsknoten** (ConnectivityNode) ist die Steckdosenleiste. Alles, was in demselben Knoten steckt, ist verbunden, ohne jeden Widerstand dazwischen.

Hier ist die 10-kV-Seite unseres Heimat-Umspannwerks, eine Zeile für jeden Stecker:

<cim-example src="hammarvattnet-terminals.rq"></cim-example>

Am besten von unten lesen. Vier Stecker stecken im Knoten ST3_A10_HAMMARVA: die Sammelschiene und je eine Seite von drei Leistungsschaltern. Nehmen wir nun einen Leistungsschalter, `FS10-ST3_LAST-S`. Seine Seite 2 steckt im Knoten $BUS_1531, zusammen mit der Last ST3_T1_LAST. Der Weg von der Sammelschiene zur Last ist also:

```
ST3_A10_HAMMARVA ── breaker FS10-ST3_LAST-S ── $BUS_1531 ── load ST3_T1_LAST
```

Vergleichen Sie das mit der rechten Hälfte des [Schaltbilds](./meet-svedala#meet-your-home-substation). Es ist dieselbe Information. Das Schaltbild ist für Menschen, die Tabelle für den Computer.

## Warum so kompliziert? {#why-so-complicated}

Ein direkter Verweis vom Leistungsschalter auf die Last wäre kürzer. Aber er genügt nicht:

- In einem Knoten können beliebig viele Stecker stecken. Um zehn Dinge an einer Sammelschiene direkt miteinander zu verbinden, bräuchte man 45 Verweise.
- Ein Leistungsschalter hat zwei Seiten, und es ist wichtig, welche welche ist. Ein Stecker hat eine Nummer, `cim:ACDCTerminal.sequenceNumber`.
- Die interessanten Messwerte gehören zu den Steckern. Eine Leitung hat an jedem Ende eine andere Leistung, weil unterwegs etwas verloren geht.

Deshalb ist das Terminal das häufigste Objekt im Modell.

## Die Pfeile gehen vom Terminal aus {#the-arrows-point-away-from-the-terminal}

Das Terminal kennt sein Betriebsmittel (`cim:Terminal.ConductingEquipment`) und seinen Knoten (`cim:Terminal.ConnectivityNode`). Das Betriebsmittel und der Knoten wissen nichts vom Terminal. Das ist typisch für CIM und überrascht fast jeden. Zum Glück kann eine Abfrage einem Pfeil in beide Richtungen folgen.

::: tip Zum Ausprobieren
Sehen Sie sich die andere Seite des Transformators an. Ändern Sie `"HAMMARVATT_G_ST3"` in `"HAMMARVATT_5_ST3"`. Dort liegen die Enden von zwei Leitungen. Wie heißen sie?
:::

*Quelle: Beschreibungen der Klassen in den Vokabularen von CGMES 3.0.*

Weiter: [Vom einzelnen Netz zum Ganzen](./exchange)
