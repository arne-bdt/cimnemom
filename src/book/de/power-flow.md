---
original: "aec19bed7d91"
---

# Das Ergebnis einer Lastflussberechnung lesen

Was gebaut ist, ist bekannt, und auch, welche Schalter geschlossen sind. Wohin fließt nun die Leistung? Niemand sagt den Leitungen, wie viel sie tragen sollen. Das entscheidet die Physik, und eine **Lastflussberechnung** (power flow) liefert die Antwort.

## Was hineingeht und was herauskommt {#what-goes-in-what-comes-out}

Eine Lastflussberechnung betrachtet einen Moment, in dem das Netz in einem stationären Zustand ist. Sie braucht drei Dinge:

| Eingabe | Welche Frage sie beantwortet | Beispiel |
|---|---|---|
| EQ | Was ist da? | Der Widerstand einer Leitung |
| SSH | Was nehmen wir an? | Die Last einer Stadt, die Leistung eines Generators, der Zustand eines Schalters |
| TP | Was ist ein Knoten? | Ein [Topologieprozessor](./topology#from-nodes-to-buses) ermittelt das aus den Schaltern. Viele Werkzeuge machen das als ersten Schritt. |

Die Unbekannten sind die Spannungen: ein Betrag und ein Winkel für jeden Knoten. Sobald man sie kennt, lässt sich jeder Fluss mit einer Formel berechnen. Das Ergebnis ist das Profil SV. Das sind seine Objekte in Svedala:

| Klasse | Objekte | Bedeutung |
|---|---|---|
| `cim:SvVoltage` | 118 | Betrag (kV) und Winkel (Grad) der Spannung an einem topologischen Knoten |
| `cim:SvPowerFlow` | 2.409 | Wirkleistung (MW) und Blindleistung (Mvar) an einem Terminal |
| `cim:SvTapStep` | 11 | Die Stellung eines Stufenschalters an einem Transformator |
| `cim:SvShuntCompensatorSections` | 46 | Wie viele Stufen einer Kompensationsanlage eingeschaltet sind |
| `cim:SvSwitch` | 1.470 | Der [Zustand eines Schalters](./switch-state) in der Berechnung |
| `cim:SvStatus` | 1.916 | Ist dieses Betriebsmittel in der Berechnung in Betrieb? |
| `cim:TopologicalIsland` | 2 | Knoten, die miteinander verbunden sind |

Keines davon hat einen Namen, der weiterhilft. Ein SV-Objekt ist ein Klebezettel auf etwas aus EQ oder TP. Ohne diese Profile ist es nur eine Zahl.

## Mit den Spannungen anfangen {#start-with-the-voltages}

Das sind die zehn höchsten Spannungen im 400-kV-Netz. Die letzte Spalte vergleicht jede mit der Nennspannung:

<cim-example src="power-flow-voltages.rq"></cim-example>

454 kV! In den meisten Teilen Europas endet der übliche Bereich für ein 400-kV-Netz bei 105 %, und das sind 420 kV. Mathematisch ist die Berechnung also in Ordnung, das Netz ist es nicht. Es sind Testdaten, es kam also kein Betriebsmittel zu Schaden.

::: tip Zum Ausprobieren
Ändern Sie `DESC(?percent)` in `?percent` und entfernen Sie die Zeile mit `FILTER`. Jetzt erscheinen die niedrigsten Spannungen aller Knoten. Die niedrigste liegt bei 96,2 %.
:::

Der Winkel ist weniger vertraut, aber er sagt mehr über den Fluss. Wirkleistung fließt meistens vom Knoten mit dem größeren Winkel zum Knoten mit dem kleineren. Man kann an Wasser denken, das bergab läuft. Nur die *Differenz* hat eine Bedeutung. Also muss jemand festlegen, wo null ist.

## Netzinseln und der Knoten, an dem null ist {#islands-and-the-bus-where-zero-is}

Eine Netzinsel (topological island) ist eine Gruppe von Knoten, zwischen denen es eine Verbindung gibt. Jede Insel hat einen Knoten als Winkelreferenz, `cim:TopologicalIsland.AngleRefTopologicalNode`. Diese Abfrage beginnt mit allen topologischen Knoten aus TP und sucht ihre Inseln:

<cim-example src="power-flow-islands.rq"></cim-example>

Am besten von unten lesen:

- `Island_002` hat zwei Knoten. Es ist die Kuppelleitung `TieLine_SD_BO3` mit einer Spannung von der anderen Seite der Grenze. Ihr Ende in Svedala ist nicht mit dem Rest des Netzes verbunden.
- `Island_001` ist das Hauptnetz mit 116 Knoten.
- Die erste Zeile hat keine Insel. Diese 119 Knoten haben keine Spannung, und einer davon ist die einsame [Sammelschiene C130](./topology#from-nodes-to-buses) in Storfors.

Eine fehlende Spannung bedeutet nicht 0 kV. Sie bedeutet, dass die Berechnung nichts über diesen Knoten sagt. Diese Lücke darf man nicht mit einer Null füllen.

## Einer muss die Differenz bezahlen {#somebody-must-pay-the-difference}

Vor der Berechnung kennt niemand die Verluste. Also kann niemand im Voraus sagen, wie viel alle Generatoren zusammen erzeugen müssen. Der übliche Trick: Eine Stelle behält ihren angenommenen Wert nicht und übernimmt die Differenz. Sie heißt **Slack**. Manche Werkzeuge verteilen die Differenz auf mehrere Generatoren.

Man findet ihn, wenn man die Annahme in SSH mit dem Ergebnis in SV vergleicht:

<cim-example src="power-flow-slack.rq"></cim-example>

Nur eine Maschine weicht ab. Für `HÄLLAN_G1` waren 493 MW angenommen, und sie erzeugt 94 MW. (Warum ist der Wert negativ? Das steht im nächsten Abschnitt.) Ihr Knoten ist auch die Winkelreferenz, mit genau 0 Grad. Die beiden Aufgaben gehören oft zusammen, aber sie sind nicht dasselbe: Bei der einen geht es um Megawatt, bei der anderen um Winkel.

Nun zur Größe. Der Slack hat sich um 399 MW verschoben, und alle anderen Maschinen haben ihre Werte behalten. Die Annahmen passten nicht zusammen: Sie enthielten 399 MW zu viel Erzeugung, obwohl die Verluste schon eingerechnet sind. Ein großer Slack ist ein guter Grund, die Eingaben noch einmal anzusehen.

## In welche Richtung fließt es? {#which-way-does-it-flow}

`cim:SvPowerFlow.p` gehört zu einem Terminal, und [sein Vorzeichen ist eine Richtung](./numbers#the-sign-is-a-direction). Positiv heißt: vom Knoten in das Betriebsmittel. Eine Last ist also positiv und ein Generator negativ. Eine Leitung hat zwei Terminals und deshalb zwei Werte:

<cim-example src="power-flow-line-ends.rq"></cim-example>

An Ende 1 nimmt die Leitung CL1 491,567 MW aus ihrem Knoten auf. An Ende 2 hat sie −480,449 MW, dort gibt sie also Leistung ab. Der Fluss geht von Ende 1 nach Ende 2, von 14,3 zu 2,6 Grad. Bergab.

Bei FL11 geht der Fluss von Ende 2 nach Ende 1. Die Nummern der Enden sagen nichts über die Richtung. Das tut nur das Vorzeichen.

**Die Summe der beiden Werte** sind die Verluste:

- CL1: 491,567 − 480,449 = 11,118 MW
- FL11: 410,045 − 391,892 = 18,153 MW

Diese Leistung heizt die Luft. Bei der Wirkleistung darf die Summe nicht negativ sein, denn eine Leitung erzeugt keine Energie. Dieselbe Rechnung mit der letzten Spalte ergibt für CL1 −50 Mvar. Das ist kein Fehler. Eine lange Leitung ist auch ein Kondensator. Solange sie weniger als ihre natürliche Leistung überträgt, liefert sie Blindleistung. Bei 400 kV kann das noch bei mehreren hundert Megawatt so sein.

Das [Kochbuch](./cookbook#which-lines-lose-the-most) findet die Leitungen mit den größten Verlusten. Die Summe für das ganze Netz stand schon in [Das ist Svedala](./meet-svedala#who-makes-the-power-and-who-takes-it): 208 MW.

## Wie voll ist eine Leitung? {#how-full-is-a-line}

Für die Auslastung braucht man einen Strom und einen Grenzwert. SV enthält keinen Strom, man berechnet ihn also aus Leistung und Spannung wie in [Zahlen, die lügen](./numbers#is-the-line-overloaded). Dann teilt man ihn durch den dauerhaften Grenzwert. Eine Leitung hat an jedem Ende einen anderen Strom, und der größere zählt.

<cim-example src="power-flow-loading.rq"></cim-example>

SPARQL hat keine Quadratwurzel, deshalb ist die letzte Spalte das *Quadrat* der Auslastung. Ein Wert über 1 ist eine Überlastung. Die Wurzel aus 1,183 ist 1,09: CL5 ist mit 109 % ihres Grenzwerts belastet. Die nächste Leitung hat 0,514, und das sind 72 %.

::: tip Zum Ausprobieren
Ändern Sie `MAX(?square)` in `MIN(?square)`, in der Zeile mit `SELECT` und in der Zeile mit `ORDER BY`. Jetzt zählt das Ende mit dem kleineren Strom. Wie sieht CL5 von dort aus?
:::

## Ist sie konvergiert? {#did-it-converge}

Für die Spannungen gibt es keine direkte Formel. Ein Werkzeug beginnt mit einem Schätzwert, sieht sich die Abweichung an jedem Knoten an, verbessert die Schätzung und wiederholt das. Wenn die Abweichung an jedem Knoten unter einer kleinen Toleranz liegt, ist die Berechnung **konvergiert**. Sie hat eine Lösung.

Manchmal wird die Abweichung nicht kleiner. Dann *divergiert* die Berechnung, und es gibt kein brauchbares Ergebnis. Typische Ursachen:

- Das Netz kann die angenommene Leistung nicht übertragen. Das ist eine echte Erkenntnis über das Netz.
- Eine Eingabe ist falsch: eine Last in kW statt in MW oder ein Widerstand, bei dem das Komma verloren ging.
- Eine Insel hat keinen Generator, der die Spannung regelt.
- Der erste Schätzwert lag zu weit weg. Ein anderer Startwert kann helfen.

Was sieht man davon in den Daten? Vielleicht gar kein SV-Modell, oder Spannungen nur für einen Teil der Inseln. `cim:SvStatus.inService` beantwortet die Frage nicht. Laut Beschreibung kann das Betriebsmittel in Betrieb sein, obwohl niemand seine Insel gelöst hat. Also zählt man die Spannungen, wie im Beispiel mit den Inseln.

Und umgekehrt: Konvergiert heißt nicht gut. Das Ergebnis von Svedala hat 454 kV und eine überlastete Leitung. Die Berechnung nimmt beides hin.

## Was, wenn eine Leitung ausfällt? {#what-if-a-line-fails}

Auch ein Netz ohne Überlastung kann in Gefahr sein. Stellen Sie sich zwei Transformatoren nebeneinander vor, jeder mit 70 % seines Grenzwerts ausgelastet. Einer fällt aus. Seine Leistung verschwindet nicht, sie nimmt den anderen Weg, und der zweite Transformator trägt nun ungefähr 140 %. Schaltet der Schutz auch diesen ab, bekommt das nächste Netzelement noch mehr ab. So beginnen große Stromausfälle.

Deshalb stellt ein Betreiber nach jeder Lastflussberechnung eine zweite Frage: *Übersteht das Netz den Ausfall jedes beliebigen einzelnen Elements?* Das ist das **(n-1)-Kriterium**: Von den n Elementen fehlt eines. Europäische Regeln machen es zur täglichen Pflicht der Übertragungsnetzbetreiber.

In den Daten gibt es dafür keinen Trick. Ein Werkzeug nimmt ein Element heraus, berechnet den Lastfluss neu, vergleicht das Ergebnis mit den Grenzwerten und setzt das Element wieder ein. Dann macht es dasselbe mit dem nächsten. Ein Netz mit 9.000 Elementen braucht 9.000 Lastflussberechnungen.

Drei Arten von Antworten sind schlechte Nachrichten:

- **Eine Überlastung oder eine falsche Spannung** irgendwo anders im Netz.
- **Ein Teil des Netzes ohne Versorgung**, weil das Element seine einzige Verbindung war.
- **Gar keine Lösung.** Die Berechnung divergiert, und vielleicht hätte auch das echte Netz keinen stabilen Zustand mehr. Solche Fälle sieht man sich zuerst an.

Hier hilft ein Grenzwert für kurze Zeit. Kann der zweite Transformator zehn Minuten lang 140 % tragen, hat der Betreiber zehn Minuten zum Handeln. Deshalb hat ein Grenzwert in EQ einen Typ mit einer [Dauer](./numbers#is-the-line-overloaded).

[Arbeiten mit cimnemom](./work-with-cimnemom#calculate-a-power-flow) zeigt einen Server, der diese Berechnungen macht.

## Ein Ergebnis hat ein Haltbarkeitsdatum {#a-result-has-an-expiry-date}

Ein SV-Modell beantwortet eine Frage: Was passiert mit *genau diesem* EQ, SSH und TP? Sein [Header](./model-header#follow-the-chain) nennt das TP-Modell, das es braucht, und dieses führt zu SSH und EQ.

Nun ändert jemand eine Last in SSH. Die SV-Datei ist immer noch gültig und hat immer noch ein Datum. Aber sie beschreibt ein Netz, das niemand mehr annimmt. Jede Spannung kann anders sein, auch weit weg von der Änderung. Wurde ein Schalter betätigt, können sich auch die Knoten ändern, und manche Klebezettel von SV kleben an nichts mehr.

Es gelten also drei Regeln:

- Ein Ergebnis nie mit neueren Eingaben kombinieren. [Das Ergebnis, das zu alt ist](./model-header#the-result-that-is-too-old) zeigt diese Falle in den Daten von Svedala.
- Nach jeder Änderung einer Eingabe neu rechnen.
- Einen Wert in SV nie von Hand korrigieren. Geändert wird die Eingabe.

Ein Server für Modelle kann darauf achten. [Arbeiten mit cimnemom](./work-with-cimnemom#calculate-a-power-flow) zeigt einen, der alte Ergebnisse weglässt und neue berechnet.

*Quellen: Beschreibungen in den Vokabularen von CGMES 3.0 aus der [ENTSO-E Application Profiles Library](https://github.com/entsoe/CGMES-AP) (IEC 61970-600-2). IEC 61970-456 beschreibt berechnete Zustände. Die Spannungsbereiche und das (n-1)-Kriterium stehen in der [Verordnung (EU) 2017/1485](https://eur-lex.europa.eu/eli/reg/2017/1485/oj), Anhang II und Artikel 35.*

Weiter: [Die Grenze zwischen zwei Netzen](./boundaries)
