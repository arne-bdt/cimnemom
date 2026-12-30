---
original: "495c56d49cc1"
---

# Semantischer Leitfaden für CIM/CGMES

Ein Netzmodell ist ein Graph: Leistungsschalter liegen in Spannungsebenen, Spannungsebenen gehören zu Umspannwerken, und Leitungen verbinden sie.
Dieser Leitfaden erklärt die Sprache, in der Netzbetreiber solche Modelle beschreiben, und er zeigt, wie man dem Graphen Fragen stellt.

Es ist keine Installation nötig und auch kein Vorwissen über CIM. Jedes Beispiel läuft im Browser. Ändern Sie es, machen Sie es kaputt, und mit **Zurücksetzen** kommt die erste Fassung zurück.

Hier geht es los: [Warum es CIM gibt](./why-cim).

## Welcher Weg passt? {#pick-your-path}

**Das ist alles neu für mich.** Dann von oben nach unten lesen. Die Seiten sind kurz, und die meisten enthalten eine kleine Aufgabe.

**Ich kenne Stromnetze, aber kein RDF.** Die Einführung lässt sich schnell lesen. Mehr Zeit verdienen danach [Alles ist ein Triple](./what-is-rdf), [Leistungsschalter finden](./find-the-breakers) und [Zählen und addieren](./count-and-add). Weiter geht es mit [Profile](./profiles) und dann bis zum Ende von [Ergebnisse der Lastflussberechnung](./power-flow). Identität, Klassen und das Wörterbuch können warten.

**Ich kenne RDF, aber keine Stromnetze.** Die Einführung ist für Sie geschrieben, vor allem [Terminals und Knoten](./terminals).

**Ich schreibe Software für CIM.** Die Fallen stehen in [Identität](./identity), [Klassen](./classes), [Der Modell-Header](./model-header) und [Zahlen](./numbers).

**Ich entwerfe Systeme, die Modelle austauschen.** Interessant sind [Die Grenze zwischen zwei Netzen](./boundaries), [Mehrere Netze zusammenführen](./assembly), [Nur die Änderungen senden](./differences) und [Was heißt hier „gültig“?](./validity)

**Ich brauche jetzt eine Abfrage.** Die gibt es im [SPARQL-Kochbuch](./cookbook).

**Ich suche ein einzelnes Wort oder ein einzelnes Thema.** Es gibt eine Liste der [Abkürzungen](./abbreviations) und eine Seite über alles, was [nicht in diesem Buch steht](./not-covered).

## Über die Beispiele {#about-the-examples}

Die Beispiele verwenden Svedala, ein synthetisches Übertragungsnetz aus den [ReliCapGrid](https://github.com/entsoe/ReliCapGrid)-Testmodellen von ENTSO-E (Lizenz CC BY-SA 4.0). Niemand bekommt Strom daraus, aber es hat die Größe und die Eigenheiten eines echten Modells. [Über die Daten](./about-the-data) sagt genau, was wir verwenden und was wir geändert haben.

Fragen an das eigene Modell sind auch möglich: Klicken Sie unter einem Beispiel auf **Eigenen Endpunkt verwenden**. Die Abfrage geht dann an Ihren SPARQL-Server und sonst nirgendwohin. [Das eigene Netz verwenden](./own-data) zeigt, wie man einen solchen Server einrichtet.
