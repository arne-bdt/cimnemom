---
original: "78f89f1f7d92"
---

# Zahlen, die lügen

Was ist mehr, 20 oder 110? Fragen wir einen Computer, der beides für Text hält:

<cim-example src="text-or-number.rq"></cim-example>

Das sind die Standardspannungen des Netzes. Die Abfrage sortiert nach dem Text, und da kommt „110“ vor „20“, wie in einem Lexikon.

## Woher der Text kommt {#where-the-text-comes-from}

CIMXML schreibt `<cim:BaseVoltage.nominalVoltage>110</…>`. Dass das eine Zahl ist, steht dort nicht. Der Typ steht im [Wörterbuch](./dictionary) des Profils, und dort ist es eine Spannung mit einem Gleitkommawert. Ein Werkzeug, das CGMES kennt, schlägt das nach. Ein allgemeines RDF-Werkzeug tut das nicht, und jeder Wert wird zu Text. Die Daten für dieses eine Beispiel haben wir ohne die Typen geladen.

::: tip Zum Ausprobieren
Fügen Sie `FILTER (?text > 100)` vor der letzten geschweiften Klammer ein. Alle Zeilen verschwinden ohne Fehlermeldung, weil sich Text und Zahl nicht vergleichen lassen. Ändern Sie es in `FILTER (xsd:float(?text) > 100)`.
:::

Übrigens schreiben manche Werkzeuge und Dateien `3.8E2` für diese Art von Zahl. Das ist einfach 380 im Sonntagsanzug.

## Das Vorzeichen ist eine Richtung {#the-sign-is-a-direction}

`cim:SvPowerFlow.p` ist positiv, wenn Leistung den Knoten verlässt und in das Betriebsmittel fließt. Dieselbe Konvention gilt für Lasten und Maschinen. Die Last in Hammarvattnet nimmt 0,75 MW ab und hat `p = 0.749655`. Der Generator dort erzeugt 4,2 MW und hat `p = -4.20678`. Man liest es als „Wie viel nimmt dieses Ding aus dem Knoten?“.

Deshalb kann man die Flüsse von allem addieren, was an einem Knoten angeschlossen ist, und die Summe ist null. Oder fast.

## Gleitkommazahlen nie auf Gleichheit prüfen {#never-ask-floats-for-equality}

Gleitkommazahlen sind gerundet, und beim Schreiben einer Datei wird jedes Mal noch einmal gerundet. Eine Summe, die null sein muss, ist oft `0.0004`. Deshalb mit einer Toleranz vergleichen: `ABS(?sum) < 0.01` und nicht `?sum = 0`. Die Toleranz legt man gemeinsam mit den Menschen fest, die das Ergebnis verwenden.

Zwei Werkzeuge können auch zwei verschiedene Summen liefern, weil eines davon mit mehr Stellen addiert. Bei den Verlusten von Svedala sagt ein Werkzeug 207,553062 MW und ein anderes 207,55316 MW. In der Leitwarte bemerkt das niemand. Wer wirklich überall dieselben Ziffern braucht, schreibt `SUM(xsd:decimal(STR(?p)))`. Das nimmt jede Zahl genau so, wie sie geschrieben ist, und rechnet mit Dezimalzahlen.

Kann man den Effekt sehen? Ein Grenzwert hat in CGMES 3.0 zwei Werte: `cim:CurrentLimit.normalValue` in EQ und `cim:CurrentLimit.value` in SSH. An einem heißen Tag kann der zweite niedriger sein. Wo unterscheiden sie sich in Svedala?

<cim-example src="limit-values.rq"></cim-example>

Kein heißer Tag. Die Unterschiede liegen in der letzten Stelle. Es sieht so aus, als hätte jemand zweimal gerundet, und zwar auf verschiedene Weise.

## Ist die Leitung überlastet? {#is-the-line-overloaded}

Ein Grenzwert in Ampere hat in den Ergebnissen kein direktes Gegenstück. SV enthält Leistung und Spannung. Für drei Phasen gilt S = √3 · U · I. Standard-SPARQL hat keine Quadratwurzel, also vergleichen wir Quadrate:

<cim-example src="line-limits.rq"></cim-example>

So viele überlastete Leitungen! Bevor Sie die Leitwarte anrufen, lohnt ein Blick auf die Zahlen. Die Namen beginnen mit `tatl` oder `patl`. PATL ist der Strom, den eine Leitung dauerhaft führen kann, und TATL ist ein Grenzwert für kurze Zeit, hier 600 Sekunden. Fast alle Grenzwertverletzungen betreffen einen TATL von genau 500 A.

::: tip Zum Ausprobieren
Ist das plausibel? Nehmen Sie die Leitung CL13. Ersetzen Sie alles nach `WHERE` durch dies:

```sparql
{
  GRAPH cgmes:model:EQ {
    ?l cim:OperationalLimit.OperationalLimitSet/cim:OperationalLimitSet.Terminal
        /cim:Terminal.ConductingEquipment/cim:IdentifiedObject.name ?name ;
      cim:IdentifiedObject.name ?limit .
    FILTER (?name = "CL13")
  }
  GRAPH cgmes:model:SSH { ?l cim:CurrentLimit.value ?ampere }
}
```
:::

Die Leitung kann dauerhaft 3.600 A führen, aber zehn Minuten lang nur 500 A? Das kann nicht stimmen, denn für kurze Zeit ist *mehr* Strom erlaubt. Hat jemand die beiden Werte vertauscht? Nein: Jeder Kurzzeit-Stromgrenzwert in Svedala beträgt genau 500 A, bei 11 kV und bei 400 kV. 500 A sieht also nach einem Platzhalter in den Testdaten aus, und mit der Leitung ist alles in Ordnung.

Eine Leitung bleibt übrig, die ihren dauerhaften Grenzwert verletzt: CL5. Dort liegt er bei 600 A.

*Quelle: Einheiten, Vorzeichen und Grenzwerte aus den Vokabularen von CGMES 3.0 (IEC 61970-600-2).*

Weiter: [Transformatoren und Spannungsregelung](./transformers)
