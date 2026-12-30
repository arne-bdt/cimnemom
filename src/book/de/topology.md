---
original: "80d92629c972"
---

# Ein Gang durch das Netz

[Terminals und Knoten](./terminals) sind bekannt. Ein Schritt von Knoten zu Knoten besteht aus vier Sprüngen: zurück zum Terminal, weiter zum Betriebsmittel, zurück zu dessen anderem Terminal, weiter zum nächsten Knoten. Das `^` bedeutet „gegen die Pfeilrichtung“.

Das ist ein Schritt von der Hauptsammelschiene in Storfors aus:

<cim-example src="one-step.rq"></cim-example>

<StorforsDiagram />

Jetzt kommt ein Stern hinter den Schritt, und wir gehen so weit, wie es geht. Los geht es beim Generator:

<cim-example src="walk-the-grid.rq"></cim-example>

Ein einziger Property Path, und wir erreichen alle 13 Knoten der Station. Das klappt innerhalb eines Graphen, weil Terminals, Betriebsmittel und Knoten alle in EQ stehen. Ein Pfad [kann seinen Graphen nicht verlassen](./profiles#folders-or-one-pile).

Zu schön, um wahr zu sein? Ja. `AT131_C130_STORF` steht in der Liste, die Sammelschiene, die [abgetrennt](./switch-state) ist. Wir sind einfach durch offene Schalter hindurchgegangen. Ein Property Path sieht nur die Pfeile. Er kann nicht unterwegs anhalten und nach einem Schaltzustand fragen.

::: warning Nur eine Station
Dieses Beispiel verwendet eine Datei, die nur das Umspannwerk Storfors enthält. In ganz Svedala besucht der Gang 1.192 Knoten, und die kleine Abfrage-Engine in dieser Seite wird damit nicht rechtzeitig fertig.
:::

## Von Verbindungsknoten zu topologischen Knoten {#from-nodes-to-buses}

Das Werkzeug, das es kann, heißt Topologieprozessor. Es nimmt die Verbindungsknoten aus EQ und die Schaltzustände aus SSH und klebt Knoten dort zusammen, wo ein geschlossener Schalter sie verbindet. Jeder Klumpen ist ein `cim:TopologicalNode`, ein topologischer Knoten. In der Netzberechnung heißt er kurz Knoten, auf Englisch „bus“. Das Ergebnis ist das Profil TP. (Es gibt Modelle, die anders funktionieren. Sie kommen am Ende dieser Seite.)

<cim-example src="nodes-and-buses.rq"></cim-example>

Aus den zwölf Verbindungsknoten der 135-kV-Ebene wurden zwei topologische Knoten. Der erste hat 143,3 kV. Der zweite ist die Sammelschiene C130, allein und ohne Spannung.

EQ bleibt gleich, wenn jemand einen Schalter betätigt. TP nicht. Die Topologie von 10:30 Uhr darf man nie für den Zustand von 11:30 Uhr wiederverwenden.

## Den Topologieprozessor prüfen {#check-the-topology-processor}

Seine Arbeit lässt sich testen. Die beiden Seiten eines geschlossenen Schalters müssen am selben topologischen Knoten liegen. Die beiden Seiten eines offenen Schalters liegen meistens an verschiedenen.

<cim-example src="switch-between-buses.rq"></cim-example>

Perfekt: Wo `?open` (offen) wahr ist, ist `?sameBus` (derselbe Knoten) falsch, und umgekehrt.

Und im restlichen Netz? Suchen wir geschlossene Schalter zwischen zwei verschiedenen topologischen Knoten. Es sollte keine geben.

<cim-example src="switch-contradictions.rq"></cim-example>

Siebenundvierzig! Ist die Topologie von Svedala falsch? Die zweite Spalte hilft weiter. Alle bis auf einen sind *außer Betrieb*. Eine Berechnung muss einen solchen Schalter ignorieren, also verbindet er nichts. Der Topologieprozessor hatte recht, und unsere Regel war zu einfach.

Ein Verdächtiger bleibt übrig: `FT41_SVC-S(1)`. Er ist in Betrieb und geschlossen und hat trotzdem zwei topologische Knoten. Die Erklärung liefert eine weitere Eigenschaft.

::: tip Zum Ausprobieren
Fügen Sie `cim:Switch.retained ?retained ;` nach `?s cim:Switch.normalOpen ?normal ;` ein und ergänzen Sie `?retained` in der Zeile mit `SELECT`. Nur ein Schalter sagt `true`. Raten Sie, welcher.
:::

Ein **beibehaltener** Schalter (retained) bleibt in der Berechnung sichtbar. Deshalb bekommt er zwei topologische Knoten, auch wenn er geschlossen ist. Fall gelöst. Eine Prüfung, die etwas findet, hat nicht immer recht. Aber man lernt immer etwas über die Daten oder über die Prüfung.

## Zwei Arten von Modellen {#two-kinds-of-model}

Modelle mit Verbindungsknoten und Schaltern heißen Node-Breaker-Modelle. Manche Modelle haben keine Verbindungsknoten und höchstens die beibehaltenen Schalter: Die Terminals führen direkt zu topologischen Knoten. Solche Modelle heißen Knoten-Zweig-Modelle (bus-branch models). Hier ist TP kein Ergebnis: Niemand kann es berechnen, also muss es jemand pflegen, genau wie EQ. Aus einem Node-Breaker-Modell kann man ein Knoten-Zweig-Modell berechnen. Zurück geht es nicht, denn die Schalter sind weg.

*Quellen: Beschreibungen in den Vokabularen von CGMES 3.0; ENTSO-E Quality of CGMES Datasets and Calculations, Version 4.1.4, für die Regeln zu Schaltern und topologischen Knoten.*

Weiter: [Zahlen, die lügen](./numbers)
