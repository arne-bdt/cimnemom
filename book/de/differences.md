---
original: "5fbf246afa74"
---

# Nur die Änderungen senden

Das Koordinierungszentrum Jotunheim hat die Netze zusammengeführt. Jetzt passt es den Austausch an den Grenzen an und teilt Svedala das Ergebnis mit. Der neue Zustand von Svedala besteht aus 15.891 Aussagen. Zwanzig der alten haben sich geändert. Müssen wir deshalb alles noch einmal senden?

Nein, IEC 61970-552 kennt dafür einen kleineren Umschlag: das Differenzmodell. Es enthält zwei Listen.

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

Das ist nur eine Skizze, einige Eigenschaften des Headers fehlen. RDF kennt kein „Ändern“: Wer einen Wert ändern will, nimmt eine Aussage heraus und setzt eine andere ein.

Der Wert `Statements` für `rdf:parseType` ist eine Besonderheit von CIMXML. Nach den Regeln von RDF/XML liest ein allgemeines Werkzeug den Inhalt als ein Stück XML-Text und nicht als Triples. Man braucht ein Werkzeug, das Differenzmodelle kennt.

## Die Differenz finden {#find-the-difference}

Jotunheim sendet in diesem Beispiel vollständige Modelle. Also berechnen wir die Differenz selbst: alles im neuen Zustand, was nicht im alten steht.

<cim-example src="make-difference.rq"></cim-example>

`MINUS` zieht alles ab, was schon im alten Zustand steht. Übrig bleiben die sechzehn Aussagen, die hinzukommen. Vertauschen Sie die beiden Graphen, und Sie bekommen die zwanzig Aussagen, die wegfallen. Beide Listen haben wir in eigenen Graphen gespeichert, `cgmes:forward:SSH` und `cgmes:reverse:SSH`. Nebeneinander und mit Namen erzählen sie, was passiert ist:

<cim-example src="compare-states.rq"></cim-example>

Jotunheim hat die Leistung an jedem Grenzpunkt geändert und zwei Regelungen eingeschaltet. Außerdem sind zwei Grenzwerte verschwunden, `Limit_export` und `Limit_import`: Sie haben einen alten Wert, aber keinen neuen.

## Die Differenz anwenden {#apply-it}

Der neue Zustand ist der alte ohne die entfernten Aussagen, plus die hinzugefügten. Diese Abfrage wendet die Differenz an und zeigt die Grenzpunkte:

<cim-example src="apply-difference.rq"></cim-example>

::: tip Zum Ausprobieren
Was passiert, wenn man das Entfernen vergisst? Löschen Sie die ganze Zeile mit `FILTER NOT EXISTS`. Jetzt hat jeder Grenzpunkt zwei Werte für `p` gleichzeitig. RDF stört das nicht, Ihre Lastflussberechnung schon. Eine [Regel](./validity) mit `sh:maxCount 1` fängt das ab.
:::

## Vor dem Anwenden prüfen {#check-before-you-apply}

Eine Differenz passt nur zu einem einzigen alten Modell. Jede Aussage, die sie entfernt, muss vorhanden sein, und jede Aussage, die sie hinzufügt, muss neu sein. Diese Abfrage zählt die Probleme:

<cim-example src="check-difference.rq"></cim-example>

Keine Zeilen, keine Probleme. Aber was, wenn jemand dieselbe Differenz zweimal anwendet?

::: tip Zum Ausprobieren
Ersetzen Sie in beiden Filtern `cgmes:model:SSH` durch `cgmes:model:SSH:Jotunheim`. Das ist der Zustand *nach* der Änderung. Jetzt sind alle 36 Aussagen ein Problem.
:::

Ohne ihre genaue Basis ist eine Differenz nichts wert. Deshalb:

- Lesen Sie `md:Model.Supersedes`, und stellen Sie sicher, dass Sie genau dieses Modell haben.
- Führen Sie die Prüfung von oben aus.
- Validieren Sie das *Ergebnis*. Die Differenz allein ist nie ein vollständiges Modell.

## Wann lohnt sich das? {#when-is-it-worth-it}

Differenzen sind bei großen Modellen mit kleinen Änderungen attraktiv. Dafür muss sich der Empfänger um die Historie kümmern: Geht ihm eine Differenz verloren, ist alles danach falsch. Ein vollständiges Modell ist größer, aber damit kann man jederzeit neu anfangen. Fragen Sie Ihre Partner, was sie unterstützen, bevor Sie mit Differenzen planen.

*Quellen: IEC 61970-552; ENTSO-E CGM Building Process Implementation Guide, Version 2.0, zum Anwenden von Differenzdateien. Die beiden Listen wurden für dieses Buch aus den beiden veröffentlichten Zuständen berechnet.*

Weiter: [Zwei Leute, ein Netz](./parallel-plans)
