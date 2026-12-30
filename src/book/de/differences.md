---
original: "7bf28eb791f5"
---

# Nur die Änderungen senden

Das Koordinierungszentrum Jotunheim hat die Netze zusammengeführt. Jetzt passt es den Austausch an den Grenzen an und teilt Svedala das Ergebnis mit. Der neue Zustand von Svedala hat 15.891 Aussagen. Zwanzig der alten haben sich geändert. Senden wir alles noch einmal?

IEC 61970-552 hat dafür einen kleineren Umschlag: das Differenzmodell. Es enthält zwei Listen.

- `dm:reverseDifferences`: Aussagen, die bisher galten und nicht mehr gelten. Sie werden entfernt.
- `dm:forwardDifferences`: Aussagen, die ab jetzt gelten. Sie werden hinzugefügt.

```xml
<dm:DifferenceModel rdf:about="urn:uuid:5be95f39-9369-4e53-b665-f28af861a72e">
  <md:Model.Supersedes rdf:resource="urn:uuid:059a126a-83f5-4f6e-b591-130ffc4503c1"/>
  <dm:reverseDifferences rdf:parseType="Statements">
    <rdf:Description rdf:about="#_7b87dfc6-4aa5-474d-939c-f6769c447758">
      <cim:Switch.open>false</cim:Switch.open>
    </rdf:Description>
  </dm:reverseDifferences>
  <dm:forwardDifferences rdf:parseType="Statements">
    <rdf:Description rdf:about="#_7b87dfc6-4aa5-474d-939c-f6769c447758">
      <cim:Switch.open>true</cim:Switch.open>
    </rdf:Description>
  </dm:forwardDifferences>
</dm:DifferenceModel>
```

Das ist nur eine Skizze, einige Eigenschaften des Headers fehlen. RDF kennt kein „Ändern“: Bei jeder Änderung geht eine Aussage hinaus, und eine andere kommt hinein.

Der Wert `Statements` für `rdf:parseType` ist eine Besonderheit von CIMXML. Nach den Regeln von RDF/XML liest ein allgemeines Werkzeug den Inhalt als ein Stück XML-Text und nicht als Triples. Man braucht ein Werkzeug, das Differenzmodelle kennt.

## Die Differenz finden {#find-the-difference}

Jotunheim sendet in diesem Beispiel vollständige Modelle. Also berechnen wir die Differenz selbst: alles im neuen Zustand, was nicht im alten steht.

<cim-example src="make-difference.rq"></cim-example>

`MINUS` nimmt alles weg, was es findet. Sechzehn Aussagen zum Hinzufügen bleiben übrig. Vertauscht man die beiden Graphen, bekommt man die zwanzig Aussagen zum Entfernen. Beide Listen haben wir in eigenen Graphen gespeichert, `cgmes:forward:SSH` und `cgmes:reverse:SSH`. Nebeneinander und mit Namen erzählen sie die Geschichte:

<cim-example src="compare-states.rq"></cim-example>

Jotunheim hat die Leistung an jedem Grenzpunkt geändert. Es hat zwei Regelungen eingeschaltet. Und es hat zwei Grenzwerte weggelassen, `Limit_export` und `Limit_import`. Sie haben einen alten Wert und keinen neuen.

## Die Differenz anwenden {#apply-it}

Der neue Zustand ist der alte ohne die entfernten Aussagen, plus die hinzugefügten. Diese Abfrage wendet die Differenz an und zeigt die Grenzpunkte:

<cim-example src="apply-difference.rq"></cim-example>

::: tip Zum Ausprobieren
Vergessen Sie das Entfernen. Löschen Sie die ganze Zeile mit `FILTER NOT EXISTS`. Jetzt hat jeder Grenzpunkt zwei Werte für `p` gleichzeitig. RDF stört das nicht. Ihre Lastflussberechnung schon. Eine [Regel](./validity) mit `sh:maxCount 1` fängt das ab.
:::

## Vor dem Anwenden prüfen {#check-before-you-apply}

Eine Differenz passt nur zu einem einzigen alten Modell. Jede Aussage, die sie entfernt, muss vorhanden sein, und jede Aussage, die sie hinzufügt, muss neu sein. Diese Abfrage zählt die Probleme:

<cim-example src="check-difference.rq"></cim-example>

Keine Zeilen, keine Probleme. Aber was, wenn jemand dieselbe Differenz zweimal anwendet?

::: tip Zum Ausprobieren
Ersetzen Sie in beiden Filtern `cgmes:model:SSH` durch `cgmes:model:SSH:Jotunheim`. Das ist der Zustand *nach* der Änderung. Jetzt sind alle 36 Aussagen ein Problem.
:::

Ohne ihre genaue Basis ist eine Differenz nichts wert. Deshalb:

- `md:Model.Supersedes` lesen und sicherstellen, dass genau dieses Modell vorliegt.
- Die Prüfung von oben ausführen.
- Das *Ergebnis* validieren. Die Differenz allein ist nie ein vollständiges Modell.

## Wann lohnt es sich? {#when-is-it-worth-it}

Differenzen sind bei großen Modellen mit kleinen Änderungen attraktiv. Sie machen aber auch den Empfänger für die Historie verantwortlich: Geht eine verloren, ist alles danach falsch. Ein vollständiges Modell ist größer, aber man kann immer damit anfangen. Bevor man mit Differenzen plant, sollte man die Partner fragen, was sie unterstützen.

*Quellen: IEC 61970-552; ENTSO-E CGM Building Process Implementation Guide, Version 2.0, zum Anwenden von Differenzdateien. Die beiden Listen wurden für dieses Buch aus den beiden veröffentlichten Zuständen berechnet.*

Weiter: [Zwei Personen, ein Netz](./parallel-plans)
