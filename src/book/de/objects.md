---
original: "be220f5d0337"
---

# Objekte, Klassen und Assoziationen

Öffnen Sie die Tür von Hammarvattnet und sehen Sie sich um. Was steht da alles?

<cim-example src="hammarvattnet-equipment.rq"></cim-example>

Jede Zeile steht für ein **Objekt**: ein Ding mit einer eigenen Identität. In der zweiten Spalte steht seine **Klasse**, also die Art des Dings. Von ihr hängt ab, was man über das Objekt sagen kann. Ein Leistungsschalter (Breaker) kann offen sein, eine Sammelschiene (BusbarSection) nicht.

`cim:` vor einer Klasse bedeutet, dass das Wort aus CIM stammt. `cim:ConformLoad` liest sich also als „eine Last im Sinne von CIM“. „Conform“ heißt hier: Die Last folgt dem Tagesverlauf ihrer Region.

## Drei Dinge, die man über ein Objekt sagen kann {#three-things-to-say-about-an-object}

- Seine **Klasse**: Es ist ein `cim:Breaker`.
- Seine **Attribute**: einfache Werte, zum Beispiel der Name „FS50-ST3_L1-S“.
- Seine **Assoziationen**: Verweise auf andere Objekte, zum Beispiel auf die Spannungsebene, in der es liegt.

Die Namen von Attributen und Assoziationen bestehen aus zwei Teilen mit einem Punkt dazwischen. `cim:Switch.open` ist das Attribut `open` der Klasse `Switch`. `cim:Equipment.EquipmentContainer` ist die Assoziation, die von einem Betriebsmittel zu seinem Container führt.

## Kisten in Kisten {#boxes-in-boxes}

Container bringen Ordnung in ein Modell. Sie stecken ineinander wie Kisten, und die größte steht oben:

| Ebene | Klasse | Hier |
|---|---|---|
| Region | `cim:GeographicalRegion` | Svedala |
| Teilregion | `cim:SubGeographicalRegion` | ZON_TYPNÄT_50 |
| Umspannwerk | `cim:Substation` | HAMMARVATTNET ST3 |
| Spannungsebene | `cim:VoltageLevel` | HAMMARVATT_5_ST3 |
| Betriebsmittel | `cim:Breaker` und andere | FS50-ST3_L1-S |

Ist die größte Kiste ein Land? Nicht ganz. Sie steht für das Netz **eines Betreibers**, und jeder Betreiber liefert genau eine davon. Teilen sich mehrere Betreiber ein Land, hat jeder seine eigene Region. Jede Region braucht einen eigenen Identifikator und sollte auch einen eigenen Namen bekommen. Die Regeln von ENTSO-E lassen gleiche Namen zwar zu, aber dann bringt man die Regionen leicht durcheinander.

In welche Teilregionen er seine Region aufteilt, entscheidet der Betreiber meistens selbst. Es gibt aber Ausnahmen: Eine Gleichstromverbindung zu einem anderen Netz bekommt eine eigene Teilregion, und ebenso jeder Teil eines Netzes, der nicht synchron mit dem Rest läuft. Beim Zusammenführen muss man diese Teile nämlich auseinanderhalten können.

In der Betriebsmitteldatei von Svedala suchen Sie die größte Kiste vergeblich, die Teilregionen verweisen nur auf sie. Auf die Regionen ganz oben müssen sich alle Betreiber einigen, und deshalb stehen sie in einer eigenen Datei mit [gemeinsamen Daten](./boundaries).

Sehen Sie sich das Ergebnis der Abfrage noch einmal an. Fehlt da nicht etwas aus dem Schaltbild? Richtig, der Transformator. Er verbindet zwei Spannungsebenen und kann deshalb in keiner von beiden liegen. Er liegt direkt im Umspannwerk. Bei Leitungen ist es ähnlich: Sie verbinden zwei Umspannwerke und bekommen deshalb einen eigenen Container, eine `cim:Line`.

Die Kisten verraten, wo ein Ding *ist*, aber nicht, womit es *verbunden* ist. Das ist eine andere Frage, und sie bekommt eine [eigene Seite](./terminals).

## Wie viele Arten von Dingen gibt es? {#how-many-kinds-of-things-are-there}

<cim-example src="svedala-classes.rq"></cim-example>

38 Klassen reichen für die Betriebsmittel eines ganzen Übertragungsnetzes. CIM kennt viel mehr, aber niemand verwendet alle.

Am häufigsten ist weder der Leistungsschalter noch die Leitung, sondern `cim:Terminal` mit 3.536 Objekten. Das muss etwas Wichtiges sein, und wir haben es noch nicht einmal erwähnt.

::: tip Zum Ausprobieren
Ändern Sie in der ersten Abfrage `"HAMMARVATTNET ST3"` in `"STORFORS AT131"`. Wie viele Sammelschienen gibt es dort?
:::

*Quellen: IEC 61970-301 für die Klassen; die Beschreibungen in den Vokabularen von CGMES 3.0. Für die Regionen: die Regel C:600:EQ:GeographicalRegion:EQ__4 von CGMES 3.0; ENTSO-E Quality of CGMES Datasets and Calculations, Version 4.1.4; ENTSO-E Boundary and Common Data Exchange Specification, Version 1.0.0.*

Weiter: [Terminals und Knoten](./terminals)
