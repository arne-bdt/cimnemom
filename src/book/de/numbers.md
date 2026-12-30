---
original: "4ab36823e33f"
---

# Zahlen, die lügen

Was ist mehr, 20 oder 110? Fragen wir einen Computer, der beides für Text hält:

<cim-example src="text-or-number.rq"></cim-example>

Das sind die Standardspannungen des Netzes. Die Abfrage sortiert sie als Text, und da kommt „110“ vor „20“, wie im Lexikon.

## Woher der Text kommt {#where-the-text-comes-from}

In CIMXML steht `<cim:BaseVoltage.nominalVoltage>110</…>`. Dass das eine Zahl ist, verrät die Datei nicht. Der Typ steht im [Wörterbuch](./dictionary) des Profils: eine Spannung, angegeben als Gleitkommazahl. Ein Werkzeug, das CGMES kennt, schlägt dort nach. Ein allgemeines RDF-Werkzeug tut das nicht und hält jeden Wert für Text. Um das zu zeigen, haben wir die Daten für dieses eine Beispiel ohne die Typen geladen.

::: tip Zum Ausprobieren
Fügen Sie `FILTER (?text > 100)` vor der letzten geschweiften Klammer ein. Alle Zeilen verschwinden ohne Fehlermeldung, weil sich Text und Zahl nicht vergleichen lassen. Ändern Sie den Filter nun in `FILTER (xsd:float(?text) > 100)`.
:::

Übrigens steht in manchen Dateien `3.8E2`. Das ist einfach 380 im Sonntagsanzug.

## Das Vorzeichen zeigt die Richtung {#the-sign-is-a-direction}

`cim:SvPowerFlow.p` ist positiv, wenn Leistung den Knoten verlässt und in das Betriebsmittel fließt. Dieselbe Konvention gilt für Lasten und Maschinen. Die Last in Hammarvattnet nimmt 0,75 MW ab und hat `p = 0.749655`. Der Generator dort erzeugt 4,2 MW und hat `p = -4.20678`. Das Vorzeichen beantwortet also immer dieselbe Frage: Wie viel holt sich dieses Betriebsmittel aus dem Knoten?

Addiert man die Flüsse aller Betriebsmittel an einem Knoten, kommt deshalb null heraus. Na ja, fast.

## Gleitkommazahlen nie auf Gleichheit prüfen {#never-ask-floats-for-equality}

Gleitkommazahlen sind gerundet, und beim Schreiben einer Datei wird jedes Mal noch einmal gerundet. Eine Summe, die null sein muss, ist oft `0.0004`. Vergleichen Sie deshalb mit einer Toleranz: `ABS(?sum) < 0.01` statt `?sum = 0`. Wie groß sie sein darf, legen Sie am besten zusammen mit den Leuten fest, die mit dem Ergebnis arbeiten.

Auch zwei Werkzeuge können auf verschiedene Summen kommen, weil eines davon mit mehr Stellen rechnet. Bei den Verlusten von Svedala nennt ein Werkzeug 207,553062 MW und ein anderes 207,55316 MW. In der Leitwarte bemerkt das niemand. Wer wirklich überall dieselben Ziffern braucht, schreibt `SUM(xsd:decimal(STR(?p)))`. Dann zählt jede Zahl genau so, wie sie in der Datei steht, und gerechnet wird dezimal.

Lässt sich so etwas in den Daten beobachten? Ein Grenzwert hat in CGMES 3.0 zwei Werte: `cim:CurrentLimit.normalValue` in EQ und `cim:CurrentLimit.value` in SSH. An einem heißen Tag kann der zweite niedriger sein. Wo unterscheiden sie sich in Svedala?

<cim-example src="limit-values.rq"></cim-example>

Ein heißer Tag war das nicht: Die Werte unterscheiden sich nur in der letzten Stelle. Es sieht so aus, als hätte jemand zweimal gerundet, und jedes Mal anders.

## Ist die Leitung überlastet? {#is-the-line-overloaded}

Der Grenzwert ist in Ampere angegeben, aber einen Strom sucht man in den Ergebnissen vergeblich: SV enthält Leistung und Spannung. Zum Glück gilt bei Drehstrom S = √3 · U · I. Standard-SPARQL kennt keine Quadratwurzel, also vergleichen wir die Quadrate:

<cim-example src="line-limits.rq"></cim-example>

So viele überlastete Leitungen! Bevor Sie die Leitwarte anrufen, lohnt ein Blick auf die Zahlen. Die Namen beginnen mit `tatl` oder `patl`. PATL ist der Strom, den eine Leitung dauerhaft führen kann, und TATL ist ein Kurzzeitgrenzwert, hier für 600 Sekunden. Fast alle Grenzwertverletzungen betreffen einen TATL von genau 500 A.

::: tip Zum Ausprobieren
Ist das plausibel? Nehmen Sie die Leitung CL13. Ersetzen Sie alles nach `WHERE` durch diesen Text:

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

Die Leitung kann dauerhaft 3.600 A führen, aber zehn Minuten lang nur 500 A? Das kann nicht stimmen, denn für kurze Zeit ist *mehr* Strom erlaubt. Hat jemand die beiden Werte vertauscht? Nein: Jeder Kurzzeitgrenzwert für den Strom beträgt in Svedala genau 500 A, bei 11 kV und bei 400 kV. 500 A sieht also nach einem Platzhalter in den Testdaten aus, und mit der Leitung ist alles in Ordnung.

Übrig bleibt eine einzige Leitung, die ihren dauerhaften Grenzwert verletzt: CL5. Sie darf dauerhaft 600 A führen.

*Quelle: Einheiten, Vorzeichen und Grenzwerte aus den Vokabularen von CGMES 3.0 (IEC 61970-600-2).*

Weiter: [Transformatoren und Spannungsregelung](./transformers)
