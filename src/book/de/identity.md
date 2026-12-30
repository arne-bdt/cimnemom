---
original: "2ddf4f6dc837"
---

# Wer da? Identität in CIM

In einer Datei steht ein Leistungsschalter mit seinem Namen, in einer zweiten mit seinem Schaltzustand. Woher weiß ein Computer, dass beide Dateien denselben Leistungsschalter meinen?

Am Namen erkennt er es nicht. Machen Sie die Probe: Wie oft kommt jeder Name vor?

<cim-example src="same-name.rq"></cim-example>

1.185 Objekte haben den Namen „Terminal“. Das ist völlig zulässig. Für CGMES ist ein Name ein Text für Menschen, der nicht unbedingt eindeutig ist. Selbst ein guter Name kann in die Irre führen. Wer ist CL13?

<cim-example src="who-is-cl13.rq"></cim-example>

Eine Leitung, aber auch die beiden Sätze von Grenzwerten an ihren Enden.

## Die mRID {#the-mrid}

Verlassen können Sie sich auf die mRID (master resource identifier). Sie ist eine UUID, also eine lange Zufallszahl, die niemand sonst jemals ziehen wird. Sie sieht so aus:

```
090b0ce5-64cc-4cd5-a0b6-e81bb3ba6ba5
```

In CIMXML, dem Austauschformat aus IEC 61970-552, wird die mRID zum RDF-Identifikator des Objekts. Dafür gibt es zwei Schreibweisen:

```xml
<!-- Equipment file: here is a new object. -->
<cim:Breaker rdf:ID="_7b87dfc6-4aa5-474d-939c-f6769c447758">

<!-- State file: more facts about an object that you know. -->
<cim:Breaker rdf:about="#_7b87dfc6-4aa5-474d-939c-f6769c447758">
```

`rdf:ID` führt ein Objekt ein, hier in der Betriebsmitteldatei. `rdf:about` ergänzt etwas zu einem Objekt aus einer anderen Datei. Das `#` ist kein Versehen: `rdf:ID="_7b…"` und `rdf:about="#_7b…"` bedeuten dasselbe, *wenn beide Dateien dieselbe Basisadresse haben*. Der Unterstrich steht dort, weil ein XML-Identifikator nicht mit einer Ziffer beginnen darf.

Ein Werkzeug, das CIMXML kennt, macht aus beiden Schreibweisen `urn:uuid:7b87dfc6-…`. So steht es auch in diesem Buch. In Dateien für CGMES 2.4.15 kommen auch Identifikatoren vor, die keine UUIDs sind. Daraus muss ein Werkzeug eine andere Adresse bilden.

## Die Falle {#the-trap}

CIMXML-Dateien geben keine Basisadresse (`xml:base`) an. Ein allgemeines RDF-Werkzeug nimmt dann das Nächstbeste: den Speicherort der Datei. So sieht Hammarvattnet aus, wenn man es mit einem solchen Werkzeug lädt:

<cim-example src="same-breaker-twice.rq"></cim-example>

Kein Leistungsschalter hat einen Schaltzustand, und eine Fehlermeldung gibt es auch nicht. Die Daten sind vollständig, aber jeder Leistungsschalter ist doppelt vorhanden: einmal als `file:///models/Svedala_EQ.xml#_7b87…` und einmal als `file:///models/Svedala_SSH.xml#_7b87…`. Für RDF sind zwei verschiedene IRIs zwei verschiedene Dinge, solange niemand etwas anderes sagt.

Der Teil hinter `#_` ist immer noch gleich, also lässt sich der Join retten:

<cim-example src="compare-identifiers.rq"></cim-example>

Das ist Erste Hilfe, aber keine Heilung: Bei großen Modellen ist dieser Vergleich langsam, und man braucht ihn in jeder Abfrage. Wirklich behoben ist das Problem erst, wenn der Parser für alle Dateien eines Modells dieselbe feste Basisadresse bekommt.

::: tip Zum Ausprobieren
Ändern Sie im Beispiel mit den leeren Schaltzuständen `SELECT ?name ?open` in `SELECT ?breaker ?open`. Jetzt ist die vollständige Adresse zu sehen. Hätten Sie das Problem auch ohne sie gefunden?
:::

## Doppelt angegeben und doch verschieden {#written-twice-and-different}

Das Modell wiederholt den Identifikator als Wert, `cim:IdentifiedObject.mRID`. Jedes Objekt nennt seine Nummer also zweimal. Stimmen beide immer überein? Fragen wir alle Graphen:

<cim-example src="mrid-differs.rq"></cim-example>

Bei einem Objekt nicht, einem Grenzpunkt. Das ist ein kleiner Ausrutscher in den veröffentlichten Testdaten. Das Modell funktioniert trotzdem, weil alle Verweise den Identifikator des Objekts verwenden und nicht den Wert. Ein Programm, das über den Wert verknüpft, bekommt allerdings Schwierigkeiten.

## Drei gute Gewohnheiten {#three-habits}

- Verknüpfen Sie über den Identifikator, nie über den Namen. Der Name ist zum Anzeigen da.
- Wenn ein Join nichts liefert, geben Sie zuerst die vollständigen IRIs beider Seiten aus.
- Vergeben Sie nicht bei jedem Export neue mRIDs. Ein neuer Identifikator bedeutet für alle, die die Datei bekommen, ein neues Objekt.

*Quelle: ENTSO-E RDF-Syntax User Guide, Version 2.0.0, zu `rdf:ID`, `rdf:about` und `xml:base`.*

Weiter: [Klassen und Vererbung](./classes)
