---
original: "739a04a71050"
---

# Das Ergebnis einer Lastflussberechnung lesen

Sie wissen nun, was gebaut ist und welche Schalter geschlossen sind. Aber wohin fließt die Leistung? Niemand sagt den Leitungen, wie viel sie tragen sollen. Das entscheidet die Physik, und eine **Lastflussberechnung** (power flow) liefert die Antwort.

## Was hineingeht und was herauskommt {#what-goes-in-what-comes-out}

Eine Lastflussberechnung betrachtet einen einzelnen Moment, in dem sich das Netz in einem stationären Zustand befindet. Sie braucht drei Dinge:

| Eingabe | Welche Frage sie beantwortet | Beispiel |
|---|---|---|
| EQ | Was ist da? | Der Widerstand einer Leitung |
| SSH | Was nehmen wir an? | Die Last einer Stadt, die Leistung eines Generators, der Schaltzustand eines Leistungsschalters |
| TP | Was ist ein Knoten? | Ein [Topologieprozessor](./topology#from-nodes-to-buses) ermittelt das aus den Schaltern. Viele Werkzeuge machen das als ersten Schritt. |

Die Unbekannten sind die Spannungen: ein Betrag und ein Winkel für jeden Knoten. Sobald man sie kennt, lässt sich jeder Fluss mit einer Formel berechnen. Das Ergebnis steht im Profil SV. In Svedala enthält es diese Objekte:

| Klasse | Objekte | Bedeutung |
|---|---|---|
| `cim:SvVoltage` | 118 | Betrag (kV) und Winkel (Grad) der Spannung an einem topologischen Knoten |
| `cim:SvPowerFlow` | 2.409 | Wirkleistung (MW) und Blindleistung (Mvar) an einem Terminal |
| `cim:SvTapStep` | 11 | Die Stellung eines Stufenschalters an einem Transformator |
| `cim:SvShuntCompensatorSections` | 46 | Wie viele Stufen einer Kompensationsanlage eingeschaltet sind |
| `cim:SvSwitch` | 1.470 | Der [Schaltzustand](./switch-state) in der Berechnung |
| `cim:SvStatus` | 1.916 | Ist dieses Betriebsmittel in der Berechnung in Betrieb? |
| `cim:TopologicalIsland` | 2 | Knoten, die miteinander verbunden sind |

Keines davon hat einen Namen, der weiterhilft. Ein SV-Objekt ist wie ein Klebezettel an einem Objekt aus EQ oder TP. Ohne diese Profile ist es nur eine Zahl.

## Zuerst die Spannungen {#start-with-the-voltages}

Das sind die zehn höchsten Spannungen im 400-kV-Netz. Die letzte Spalte zeigt, wie viel Prozent der Nennspannung das sind:

<cim-example src="power-flow-voltages.rq"></cim-example>

454 kV! In den meisten Teilen Europas endet der übliche Bereich für ein 400-kV-Netz bei 105 %, und das sind 420 kV. Mathematisch ist die Berechnung also in Ordnung, das Netz ist es nicht. Zum Glück sind es Testdaten: Es kamen keine Betriebsmittel zu Schaden.

::: tip Zum Ausprobieren
Ändern Sie `DESC(?percent)` in `?percent` und entfernen Sie die Zeile mit `FILTER`. Jetzt erscheinen die niedrigsten Spannungen aller Knoten. Die niedrigste liegt bei 96,2 %.
:::

Der Winkel ist weniger vertraut, verrät aber mehr über den Fluss. Wirkleistung fließt meistens vom Knoten mit dem größeren Winkel zum Knoten mit dem kleineren, so wie Wasser bergab läuft. Dabei zählt nur die *Differenz*. Wo null ist, muss also jemand festlegen.

## Netzinseln und der Knoten mit dem Winkel null {#islands-and-the-bus-where-zero-is}

Eine Netzinsel (topological island) ist eine Gruppe von Knoten, zwischen denen es eine Verbindung gibt. Jede Insel hat einen Knoten als Winkelreferenz, `cim:TopologicalIsland.AngleRefTopologicalNode`. Diese Abfrage beginnt mit allen topologischen Knoten aus TP und sucht ihre Inseln:

<cim-example src="power-flow-islands.rq"></cim-example>

Lesen Sie die Tabelle am besten von unten nach oben:

- `Island_002` hat zwei Knoten. Dahinter steckt die Kuppelleitung `TieLine_SD_BO3`, die ihre Spannung von der anderen Seite der Grenze bekommt. Ihr Ende in Svedala ist nicht mit dem Rest des Netzes verbunden.
- `Island_001` ist das Hauptnetz mit 116 Knoten.
- In der ersten Zeile steht keine Insel. Diese 119 Knoten haben keine Spannung, und einer davon ist die einsame [Sammelschiene C130](./topology#from-nodes-to-buses) in Storfors.

Eine fehlende Spannung bedeutet nicht 0 kV. Sie bedeutet, dass die Berechnung nichts über diesen Knoten sagt. Füllen Sie diese Lücke nie mit einer Null.

## Einer zahlt die Differenz {#somebody-must-pay-the-difference}

Vor der Berechnung kennt niemand die Verluste. Also kann niemand im Voraus sagen, wie viel alle Generatoren zusammen erzeugen müssen. Der übliche Trick: Ein Knoten muss sich nicht an den angenommenen Wert halten und übernimmt die Differenz. Er heißt **Slack**. Manche Werkzeuge verteilen die Differenz auf mehrere Generatoren.

Man findet ihn, wenn man die Annahme in SSH mit dem Ergebnis in SV vergleicht:

<cim-example src="power-flow-slack.rq"></cim-example>

Nur eine Maschine weicht ab. Für `HÄLLAN_G1` waren 493 MW angenommen, aber sie erzeugt nur 94 MW. (Warum die Leistung in der Tabelle negativ ist, klärt der nächste Abschnitt.) Ihr Knoten ist auch die Winkelreferenz, mit genau 0 Grad. Die beiden Aufgaben gehören oft zusammen, aber sie sind nicht dasselbe: Bei der einen geht es um Megawatt, bei der anderen um Winkel.

Bemerkenswert ist auch die Größe der Abweichung. Alle anderen Maschinen haben ihre Werte behalten, und der Slack musste 399 MW ausgleichen. Die Annahmen passten also nicht zusammen: Auch wenn man die Verluste schon einrechnet, war die Erzeugung um 399 MW zu hoch angesetzt. Hat der Slack so viel zu tun, lohnt sich ein zweiter Blick auf die Eingaben.

## In welche Richtung fließt die Leistung? {#which-way-does-it-flow}

`cim:SvPowerFlow.p` gehört zu einem Terminal, und [sein Vorzeichen zeigt die Richtung](./numbers#the-sign-is-a-direction). Positiv heißt: vom Knoten in das Betriebsmittel. Eine Last ist also positiv und ein Generator negativ. Eine Leitung hat zwei Terminals und deshalb zwei Werte:

<cim-example src="power-flow-line-ends.rq"></cim-example>

An Ende 1 nimmt die Leitung CL1 491,567 MW aus ihrem Knoten auf. An Ende 2 stehen −480,449 MW, dort gibt sie also Leistung ab. Die Leistung fließt von Ende 1 nach Ende 2, von 14,3 zu 2,6 Grad: bergab.

Bei FL11 ist es umgekehrt, dort fließt sie von Ende 2 nach Ende 1. Die Nummern der Enden sagen nichts über die Richtung, das tut nur das Vorzeichen.

**Addieren Sie die beiden Werte**, und Sie haben die Verluste:

- CL1: 491,567 − 480,449 = 11,118 MW
- FL11: 410,045 − 391,892 = 18,153 MW

<DownhillLine />

Damit heizen die Leitungen die Luft. Bei der Wirkleistung darf die Summe nicht negativ sein, denn eine Leitung erzeugt keine Energie. Dieselbe Rechnung mit der letzten Spalte ergibt für CL1 −50 Mvar. Das ist kein Fehler. Eine lange Leitung ist auch ein Kondensator. Solange sie weniger als ihre natürliche Leistung überträgt, liefert sie Blindleistung. Bei 400 kV kann das noch bei mehreren hundert Megawatt so sein.

Ein Rezept im [Kochbuch](./cookbook#which-lines-lose-the-most) findet die Leitungen mit den größten Verlusten. Die Summe für das ganze Netz stand schon in [Das ist Svedala](./meet-svedala#who-makes-the-power-and-who-takes-it): 208 MW.

## Wie voll ist eine Leitung? {#how-full-is-a-line}

Für die Auslastung braucht man einen Strom und einen Grenzwert. SV enthält keinen Strom, man berechnet ihn also aus Leistung und Spannung wie in [Zahlen, die lügen](./numbers#is-the-line-overloaded). Dann teilt man ihn durch den dauerhaften Grenzwert. Eine Leitung hat an jedem Ende einen anderen Strom, und der größere zählt.

<cim-example src="power-flow-loading.rq"></cim-example>

SPARQL hat keine Quadratwurzel, deshalb ist die letzte Spalte das *Quadrat* der Auslastung. Ein Wert über 1 bedeutet eine Überlastung. Die Wurzel aus 1,183 ist 1,09: CL5 ist zu 109 % ausgelastet. Die nächste Leitung hat den Wert 0,514, das sind 72 %.

::: tip Zum Ausprobieren
Ändern Sie `MAX(?square)` in `MIN(?square)`, in der Zeile mit `SELECT` und in der Zeile mit `ORDER BY`. Jetzt zählt das Ende mit dem kleineren Strom. Wie sieht CL5 von dort aus?
:::

## Ist die Berechnung konvergiert? {#did-it-converge}

Für die Spannungen gibt es keine direkte Formel. Ein Werkzeug beginnt mit einem Schätzwert, sieht sich die Abweichung an jedem Knoten an, verbessert die Schätzung und wiederholt das Ganze. Liegt die Abweichung an jedem Knoten unter einer kleinen Toleranz, ist die Berechnung **konvergiert**: Sie hat eine Lösung gefunden.

Manchmal wird die Abweichung nicht kleiner. Dann *divergiert* die Berechnung, und es gibt kein brauchbares Ergebnis. Typische Ursachen:

- Das Netz kann die angenommene Leistung nicht übertragen. Das ist eine echte Erkenntnis über das Netz.
- Eine Eingabe ist falsch: eine Last in kW statt in MW oder ein Widerstand, bei dem das Komma verloren ging.
- Eine Insel hat keinen Generator, der die Spannung regelt.
- Der erste Schätzwert lag zu weit daneben. Ein anderer Startwert kann helfen.

Was sieht man davon in den Daten? Vielleicht gibt es gar kein SV-Modell, oder es enthält nur für einen Teil der Inseln Spannungen. `cim:SvStatus.inService` hilft nicht weiter: Laut Beschreibung kann ein Betriebsmittel in Betrieb sein, obwohl es für seine Insel keine Lösung gibt. Zählen Sie also lieber die Spannungen, wie im Beispiel mit den Inseln.

Umgekehrt heißt konvergiert noch lange nicht gut. Im Ergebnis von Svedala stehen 454 kV und eine überlastete Leitung, und die Berechnung stört sich an beidem nicht.

## Was, wenn eine Leitung ausfällt? {#what-if-a-line-fails}

Auch ein Netz ohne Überlastung kann in Gefahr sein. Stellen Sie sich zwei Transformatoren nebeneinander vor, jeder zu 70 % ausgelastet. Einer fällt aus. Seine Leistung verschwindet nicht, sie nimmt den anderen Weg, und der zweite Transformator trägt nun ungefähr 140 %. Schaltet der Schutz auch diesen ab, bekommt das nächste Netzelement noch mehr ab. So beginnen große Stromausfälle.

Deshalb stellt ein Betreiber nach jeder Lastflussberechnung eine zweite Frage: *Übersteht das Netz den Ausfall eines beliebigen Elements?* Das ist das **(n-1)-Kriterium**: Von n Elementen darf eines fehlen. Europäische Regeln machen es zur täglichen Pflicht der Übertragungsnetzbetreiber.

In den Daten gibt es dafür keinen Trick. Ein Werkzeug nimmt ein Element heraus, berechnet den Lastfluss neu, vergleicht das Ergebnis mit den Grenzwerten und setzt das Element wieder ein. Dann macht es dasselbe mit dem nächsten. Ein Netz mit 9.000 Elementen braucht 9.000 Lastflussberechnungen.

Drei Antworten hört dabei niemand gern:

- **Eine Überlastung oder eine unzulässige Spannung** irgendwo anders im Netz.
- **Ein Teil des Netzes ohne Versorgung**, weil das Element seine einzige Verbindung war.
- **Gar keine Lösung.** Die Berechnung divergiert, und vielleicht hätte auch das echte Netz keinen stabilen Zustand mehr. Solche Fälle sieht man sich zuerst an.

In so einem Moment hilft ein Kurzzeitgrenzwert: Hält der zweite Transformator zehn Minuten lang 140 % aus, bleiben dem Betreiber zehn Minuten zum Handeln. Deshalb gehört in EQ zum Typ eines Grenzwerts auch eine [Dauer](./numbers#is-the-line-overloaded).

[Arbeiten mit cimnemom](./work-with-cimnemom#calculate-a-power-flow) zeigt einen Server, der diese Berechnungen macht.

## Ein Ergebnis hat ein Haltbarkeitsdatum {#a-result-has-an-expiry-date}

Ein SV-Modell beantwortet eine Frage: Was passiert mit *genau diesem* EQ, SSH und TP? Sein [Header](./model-header#follow-the-chain) nennt das TP-Modell, das es braucht, und dieses führt zu SSH und EQ.

Nun ändert jemand eine Last in SSH. Die SV-Datei ist immer noch gültig und hat immer noch ein Datum. Aber sie beschreibt ein Netz, das niemand mehr annimmt. Jede Spannung kann anders sein, auch weit weg von der Änderung. Wurde ein Schalter betätigt, können sich auch die Knoten ändern, und manche Klebezettel von SV kleben an nichts mehr.

Daraus folgen drei Regeln:

- Kombinieren Sie ein Ergebnis nie mit neueren Eingaben. [Das Ergebnis, das zu alt ist](./model-header#the-result-that-is-too-old) zeigt diese Falle in den Daten von Svedala.
- Rechnen Sie nach jeder Änderung an den Eingaben neu.
- Korrigieren Sie einen Wert in SV nie von Hand. Ändern Sie stattdessen die Eingabe.

Ein Server für Modelle kann darauf achten. [Arbeiten mit cimnemom](./work-with-cimnemom#calculate-a-power-flow) zeigt einen, der alte Ergebnisse weglässt und neue berechnet.

*Quellen: Beschreibungen in den Vokabularen von CGMES 3.0 aus der [ENTSO-E Application Profiles Library](https://github.com/entsoe/CGMES-AP) (IEC 61970-600-2). IEC 61970-456 beschreibt berechnete Zustände. Die Spannungsbereiche und das (n-1)-Kriterium stehen in der [Verordnung (EU) 2017/1485](https://eur-lex.europa.eu/eli/reg/2017/1485/oj), Anhang II und Artikel 35.*

Weiter: [Die Grenze zwischen zwei Netzen](./boundaries)
