---
original: "6ed7271746e4"
---

# Terminals und Knoten

Eine Leitung kennt ihre Nachbarn nicht. Ein Leistungsschalter weiß nicht, welche Leitung er schützt. Woher weiß das Modell dann, was womit verbunden ist?

Denken Sie an Stecker und Steckdosenleisten.

- Jedes Betriebsmittel hat **Terminals**. Das sind die Stecker. Ein Leistungsschalter hat zwei, eine Leitung auch, eine Last nur einen.
- Ein **Verbindungsknoten** (ConnectivityNode) ist die Steckdosenleiste. Alles, was im selben Knoten steckt, ist miteinander verbunden, ohne jeden Widerstand dazwischen.

<PlugsAndSockets />

Derselbe Teil unseres Heimat-Umspannwerks als Tabelle, mit einer Zeile für jeden Stecker:

<cim-example src="hammarvattnet-terminals.rq"></cim-example>

Lesen Sie die Tabelle am besten von unten. Im Knoten ST3_A10_HAMMARVA stecken vier Stecker: der Stecker der Sammelschiene und je einer von drei Leistungsschaltern. Nehmen wir einen dieser Schalter, `FS10-ST3_LAST-S`. Seine Seite 2 steckt im Knoten $BUS_1531, zusammen mit der Last ST3_T1_LAST. Der Weg von der Sammelschiene zur Last sieht also so aus:

```
ST3_A10_HAMMARVA ── Leistungsschalter FS10-ST3_LAST-S ── $BUS_1531 ── Last ST3_T1_LAST
```

Vergleichen Sie das mit der rechten Hälfte des [Schaltbilds](./meet-svedala#meet-your-home-substation). Beide zeigen dasselbe: das Schaltbild für Menschen, die Tabelle für den Computer.

## Warum so kompliziert? {#why-so-complicated}

Ein direkter Verweis vom Leistungsschalter auf die Last wäre kürzer. Aber das reicht nicht:

- In einem Knoten können beliebig viele Stecker stecken. Um zehn Dinge an einer Sammelschiene direkt miteinander zu verbinden, bräuchte man 45 Verweise.
- Ein Leistungsschalter hat zwei Seiten, und man muss sie unterscheiden können. Deshalb hat jeder Stecker eine Nummer, `cim:ACDCTerminal.sequenceNumber`.
- Die interessanten Messwerte gehören zu den Steckern. Eine Leitung hat an jedem Ende eine andere Leistung, weil unterwegs etwas verloren geht.

Kein Wunder also, dass Terminals die häufigsten Objekte im Modell sind.

## Die Pfeile gehen vom Terminal aus {#the-arrows-point-away-from-the-terminal}

Das Terminal kennt sein Betriebsmittel (`cim:Terminal.ConductingEquipment`) und seinen Knoten (`cim:Terminal.ConnectivityNode`). Umgekehrt wissen das Betriebsmittel und der Knoten nichts vom Terminal. Das ist typisch für CIM und überrascht fast jeden. Zum Glück kann eine Abfrage einem Pfeil in beide Richtungen folgen.

::: tip Zum Ausprobieren
Sehen Sie sich die andere Seite des Transformators an. Ändern Sie `"HAMMARVATT_G_ST3"` in `"HAMMARVATT_5_ST3"`. Dort enden zwei Leitungen. Wie heißen sie?
:::

*Quelle: Beschreibungen der Klassen in den Vokabularen von CGMES 3.0.*

Weiter: [Vom einzelnen Netz zum Ganzen](./exchange)
