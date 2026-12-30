---
original: "7f61c5147548"
---

# Ein Gang durch das Netz

[Terminals und Knoten](./terminals) kennen Sie schon. Ein Schritt von Knoten zu Knoten besteht aus vier Sprüngen: zurück zum Terminal, weiter zum Betriebsmittel, zurück zu dessen anderem Terminal und weiter zum nächsten Knoten. Das `^` bedeutet „gegen die Pfeilrichtung“.

Hier ist ein Schritt, der an der Hauptsammelschiene von Storfors beginnt:

<cim-example src="one-step.rq"></cim-example>

<StorforsDiagram />

Jetzt setzen wir einen Stern hinter den Schritt und gehen so weit, wie wir kommen. Los geht es am Generator:

<cim-example src="walk-the-grid.rq"></cim-example>

Ein einziger Property Path, und wir erreichen alle 13 Knoten der Station. Das klappt innerhalb eines einzigen Graphen, weil Terminals, Betriebsmittel und Knoten alle in EQ stehen. Ein Pfad [kann seinen Graphen nicht verlassen](./profiles#folders-or-one-pile).

Zu schön, um wahr zu sein? Ja. In der Liste steht auch `AT131_C130_STORF`, und diese Sammelschiene ist doch [abgetrennt](./switch-state). Wir sind einfach durch offene Schalter hindurchspaziert. Ein Property Path sieht nur die Pfeile. Er kann unterwegs nicht anhalten und nach einem Schaltzustand fragen.

::: warning Nur eine Station
Dieses Beispiel verwendet eine Datei, die nur das Umspannwerk Storfors enthält. In ganz Svedala führt der Gang durch 1.192 Knoten, und damit wird die kleine Abfrage-Engine dieser Seite nicht rechtzeitig fertig.
:::

## Von Verbindungsknoten zu topologischen Knoten {#from-nodes-to-buses}

Es gibt ein Werkzeug, das auf die Schaltzustände achtet: den Topologieprozessor. Er nimmt die Verbindungsknoten aus EQ und die Schaltzustände aus SSH und klebt Knoten dort zusammen, wo ein geschlossener Schalter sie verbindet. Was zusammenklebt, wird zu einem einzigen `cim:TopologicalNode`, einem topologischen Knoten. In der Netzberechnung heißt er kurz Knoten, auf Englisch „bus“. Das Ergebnis ist das Profil TP. (Manche Modelle funktionieren anders. Zu denen kommen wir am Ende dieser Seite.)

<cim-example src="nodes-and-buses.rq"></cim-example>

Diese Abfrage betrachtet nur die 135-kV-Ebene. Aus deren zwölf Verbindungsknoten sind zwei topologische Knoten geworden. Der erste hat 143,3 kV. Der zweite ist die Sammelschiene C130, ganz allein und ohne Spannung.

Sobald jemand einen Schalter betätigt, ändert sich TP, während EQ gleich bleibt. Verwenden Sie die Topologie von 10:30 Uhr also nie für den Zustand von 11:30 Uhr.

## Den Topologieprozessor prüfen {#check-the-topology-processor}

Ob er richtig gearbeitet hat, lässt sich testen. Die beiden Seiten eines geschlossenen Schalters müssen am selben topologischen Knoten liegen. Die beiden Seiten eines offenen Schalters liegen meistens an verschiedenen.

<cim-example src="switch-between-buses.rq"></cim-example>

Perfekt: Wo `?open` (offen) wahr ist, ist `?sameBus` (derselbe Knoten) falsch, und umgekehrt.

Und im restlichen Netz? Suchen wir nach geschlossenen Schaltern zwischen zwei verschiedenen topologischen Knoten. Eigentlich dürfte es keine geben.

<cim-example src="switch-contradictions.rq"></cim-example>

Siebenundvierzig! Ist die Topologie von Svedala falsch? Die zweite Spalte hilft weiter. Alle bis auf einen sind *außer Betrieb*. Eine Berechnung muss einen solchen Schalter ignorieren, also verbindet er nichts. Der Topologieprozessor hatte recht, und unsere Regel war zu einfach.

Ein Verdächtiger bleibt übrig: `FT41_SVC-S(1)`. Er ist in Betrieb und geschlossen und hat trotzdem zwei topologische Knoten. Die Erklärung liefert eine weitere Eigenschaft.

::: tip Zum Ausprobieren
Fügen Sie `cim:Switch.retained ?retained ;` nach `?s cim:Switch.normalOpen ?normal ;` ein und ergänzen Sie `?retained` in der Zeile mit `SELECT`. Nur bei einem Schalter steht dort `true`. Raten Sie mal, bei welchem.
:::

Ein **beibehaltener** Schalter (retained) bleibt in der Berechnung sichtbar. Deshalb bekommt er zwei topologische Knoten, auch wenn er geschlossen ist. Fall gelöst. Wenn eine Prüfung etwas findet, hat sie also nicht immer recht. Aber etwas gelernt haben Sie auf jeden Fall, über die Daten oder über die Prüfung.

## Zwei Arten von Modellen {#two-kinds-of-model}

Modelle mit Verbindungsknoten und Schaltern heißen Node-Breaker-Modelle. Es gibt aber auch Modelle ohne Verbindungsknoten, die höchstens die beibehaltenen Schalter enthalten. Dort hängen die Terminals direkt an topologischen Knoten. Solche Modelle heißen Knoten-Zweig-Modelle (bus-branch models). Bei ihnen ist TP kein Ergebnis: Niemand kann es berechnen, also muss es jemand pflegen, genau wie EQ. Aus einem Node-Breaker-Modell kann man ein Knoten-Zweig-Modell berechnen. Umgekehrt geht es nicht, denn die Schalter sind weg.

*Quellen: Beschreibungen in den Vokabularen von CGMES 3.0; ENTSO-E Quality of CGMES Datasets and Calculations, Version 4.1.4, für die Regeln zu Schaltern und topologischen Knoten.*

Weiter: [Zahlen, die lügen](./numbers)
