---
original: "96ab5117a624"
---

# Wer da? Identität in CIM

Ein Leistungsschalter steht in einer Datei mit seinem Namen. In einer zweiten Datei steht er mit seinem Schaltzustand. Woher weiß ein Computer, dass beide Dateien denselben Leistungsschalter meinen?

Nicht durch den Namen. Machen Sie die Probe: Wie oft kommt jeder Name vor?

<cim-example src="same-name.rq"></cim-example>

1.185 Objekte haben den Namen „Terminal“. Das ist völlig zulässig. CGMES beschreibt einen Namen als Text für Menschen, der möglicherweise nicht eindeutig ist. Selbst ein guter Name kann in die Irre führen. Wer ist CL13?

<cim-example src="who-is-cl13.rq"></cim-example>

Eine Leitung und die beiden Sätze von Grenzwerten an ihren Enden.

## Die mRID {#the-mrid}

Der verlässliche Identifikator ist die mRID, der „master resource identifier“. Sie ist eine UUID: eine lange Zufallszahl, die niemand sonst jemals ziehen wird. Sie sieht so aus:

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

Ein Werkzeug, das CIMXML kennt, macht aus beiden Schreibweisen `urn:uuid:7b87dfc6-…`. Diese Form verwendet auch dieses Buch. In Dateien für CGMES 2.4.15 gibt es auch Identifikatoren, die keine UUIDs sind. Dann muss ein Werkzeug eine andere Adresse bilden.

## Die Falle {#the-trap}

CIMXML-Dateien geben keine Basisadresse (`xml:base`) an. Ein allgemeines RDF-Werkzeug nimmt dann das Nächstbeste: den Speicherort der Datei. Das ist Hammarvattnet, mit einem solchen Werkzeug geladen:

<cim-example src="same-breaker-twice.rq"></cim-example>

Kein Leistungsschalter hat einen Zustand. Eine Fehlermeldung gibt es auch nicht. Die Daten sind vollständig, aber jeder Leistungsschalter ist doppelt vorhanden: einmal als `file:///models/Svedala_EQ.xml#_7b87…` und einmal als `file:///models/Svedala_SSH.xml#_7b87…`. Für RDF sind zwei verschiedene IRIs zwei verschiedene Dinge, bis jemand etwas anderes sagt.

Der Teil hinter `#_` ist immer noch gleich, also lässt sich der Join retten:

<cim-example src="compare-identifiers.rq"></cim-example>

Das ist Erste Hilfe und keine Heilung. Es ist bei großen Modellen langsam, und jede Abfrage braucht es. Die Heilung: Man gibt dem Parser eine feste Basisadresse für alle Dateien eines Modells.

::: tip Zum Ausprobieren
Ändern Sie im Beispiel mit den leeren Zuständen `SELECT ?name ?open` in `SELECT ?breaker ?open`. Jetzt ist die volle Adresse zu sehen. Hätten Sie das Problem auch ohne sie gefunden?
:::

## Doppelt geschrieben und doch verschieden {#written-twice-and-different}

Das Modell wiederholt den Identifikator als Wert, `cim:IdentifiedObject.mRID`. Jedes Objekt nennt seine Nummer also zweimal. Stimmen beide immer überein? Fragen wir alle Graphen:

<cim-example src="mrid-differs.rq"></cim-example>

Bei einem Objekt nicht. Es ist ein Grenzpunkt, und das ist ein kleiner Ausrutscher in den veröffentlichten Testdaten. Das Modell funktioniert trotzdem, weil alle Verweise den Identifikator des Objekts verwenden und nicht den Wert. Ein Programm, das über den Wert verknüpft, bekommt Schwierigkeiten.

## Drei Gewohnheiten {#three-habits}

- Über den Identifikator verknüpfen. Den Namen zeigt man Menschen, aber man verknüpft nie über ihn.
- Wenn ein Join nichts liefert, zuerst die vollständigen IRIs beider Seiten ausgeben.
- Nicht bei jedem Export eine neue mRID vergeben. Ein neuer Identifikator bedeutet für alle Empfänger der Datei ein neues Objekt.

*Quelle: ENTSO-E RDF-Syntax User Guide, Version 2.0.0, zu `rdf:ID`, `rdf:about` und `xml:base`.*

Weiter: [Klassen und Vererbung](./classes)
