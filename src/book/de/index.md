---
original: "e90744c110dc"
---

# Semantischer Leitfaden für CIM/CGMES

Ein Netzmodell ist ein Graph: Leistungsschalter liegen in Spannungsebenen, Spannungsebenen gehören zu Umspannwerken, und Leitungen verbinden die Umspannwerke miteinander.
Dieser Leitfaden erklärt die Sprache, in der Netzbetreiber solche Modelle beschreiben, und zeigt Ihnen, wie Sie dem Graphen Fragen stellen.

Installieren müssen Sie nichts, und Vorwissen über CIM brauchen Sie auch nicht. Alle Beispiele laufen direkt im Browser. Probieren Sie daran herum, so viel Sie wollen. Wenn dabei etwas kaputtgeht, bringt **Zurücksetzen** die ursprüngliche Fassung zurück.

Hier geht es los: [Warum es CIM gibt](./why-cim).

## Welcher Weg passt zu Ihnen? {#pick-your-path}

**Das ist alles neu für mich.** Dann lesen Sie am besten der Reihe nach, von oben nach unten. Die Seiten sind kurz, und auf den meisten wartet eine kleine Aufgabe.

**Ich kenne Stromnetze, aber kein RDF.** Die Einführung können Sie zügig durchgehen. Nehmen Sie sich danach Zeit für [Alles ist ein Triple](./what-is-rdf), [Leistungsschalter finden](./find-the-breakers) und [Zählen und addieren](./count-and-add). Anschließend lesen Sie die Seiten von [Profile](./profiles) bis [Ergebnisse der Lastflussberechnung](./power-flow) der Reihe nach. Identität, Klassen und das Wörterbuch können warten.

**Ich kenne RDF, aber keine Stromnetze.** Die Einführung ist für Sie geschrieben, vor allem [Terminals und Knoten](./terminals).

**Ich schreibe Software für CIM.** Wo die Fallen lauern, erfahren Sie in [Identität](./identity), [Klassen](./classes), [Der Modell-Header](./model-header) und [Zahlen](./numbers).

**Ich entwerfe Systeme, die Modelle austauschen.** Für Sie sind diese Seiten gedacht: [Die Grenze zwischen zwei Netzen](./boundaries), [Mehrere Netze zusammenführen](./assembly), [Nur die Änderungen senden](./differences) und [Was heißt hier „gültig“?](./validity)

**Ich brauche schnell eine Abfrage.** Bedienen Sie sich im [SPARQL-Kochbuch](./cookbook).

**Ich suche nur ein bestimmtes Wort oder Thema.** Dafür gibt es eine Liste der [Abkürzungen](./abbreviations) und eine Seite über alles, was [nicht in diesem Buch steht](./not-covered).

## Über die Beispiele {#about-the-examples}

Die Beispiele verwenden Svedala, ein synthetisches Übertragungsnetz aus den [ReliCapGrid](https://github.com/entsoe/ReliCapGrid)-Testmodellen von ENTSO-E (Lizenz CC BY-SA 4.0). Strom bekommt daraus niemand, aber Svedala ist so groß wie ein echtes Modell und hat auch dessen Eigenheiten. Was wir genau verwenden und was wir geändert haben, steht auf der Seite [Über die Daten](./about-the-data).

Sie können auch Ihr eigenes Modell befragen: Klicken Sie unter einem Beispiel auf **Eigenen Endpunkt verwenden**. Die Abfrage geht dann an Ihren SPARQL-Server und sonst nirgendwohin. Wie Sie einen solchen Server einrichten, zeigt die Seite [Das eigene Netz verwenden](./own-data).
