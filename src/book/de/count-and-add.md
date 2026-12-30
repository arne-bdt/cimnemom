---
original: "7cae327d81e2"
---

# Zählen und addieren

Eine Liste mit 439 Leistungsschaltern beantwortet wenige Fragen. „Wie viele sind offen?“ und „Wie viel Last nimmt jede Stadt ab?“ sind bessere. Dafür muss eine Abfrage Zeilen zu Gruppen zusammenfassen.

## Eine Zeile für jede Gruppe {#one-row-for-each-group}

Jeder Leistungsschalter hat in SSH einen Schaltzustand. Zählen wir die offenen und die geschlossenen:

<cim-example src="breaker-states.rq"></cim-example>

Man liest das von innen nach außen:

1. Das Muster findet 439 Zeilen, eine für jeden Leistungsschalter.
2. `BIND` berechnet für jede Zeile einen neuen Wert und gibt ihm einen Namen. Hier macht `IF` aus `true` oder `false` ein Wort.
3. `GROUP BY ?position` fasst die Zeilen mit demselben Wort zusammen.
4. `COUNT(?breaker)` zählt die Zeilen jeder Gruppe.

Nach `GROUP BY` sind nur noch die Gruppen da. `SELECT` kann also nur das zeigen, wonach gruppiert wird, und Ergebnisse, die aus der Gruppe berechnet sind. Ein einzelner Leistungsschalter ist nicht mehr zu sehen.

::: tip Zum Ausprobieren
Fügen Sie `?breaker` in die Zeile mit `SELECT` ein. Die Abfrage bricht mit einem Fehler ab, denn die Gruppe „closed“ (geschlossen) hat 375 Leistungsschalter. Welcher davon soll es denn sein?
:::

Neben `COUNT` gibt es `SUM`, `AVG`, `MIN` und `MAX`. Sie funktionieren alle gleich.

## Megawatt addieren {#add-the-megawatts}

Die Leistung einer Last steht in SSH, der Weg zu ihrem Umspannwerk in EQ. Welche Umspannwerke nehmen mehr als 500 MW ab?

<cim-example src="load-per-substation.rq"></cim-example>

Hällan braucht so viel wie eine Großstadt. Der Rest der Liste ist viel kleiner.

Zwei Dinge sind hier neu:

- **`HAVING`** ist ein Filter für Gruppen. `FILTER` betrachtet eine Zeile, bevor addiert wird, und kann die Summe deshalb nicht kennen. `HAVING` betrachtet danach die Gruppe.
- **`SUM(?p)`** addiert die Zahlen jeder Gruppe. Das klappt, weil die Werte in unseren Daten Zahlen sind und kein Text. Die letzten Stellen können in einem anderen Werkzeug abweichen. Warum, steht in [Zahlen, die lügen](./numbers#never-ask-floats-for-equality).

Die Abfrage gruppiert nach `?s`, dem Umspannwerk selbst, und zusätzlich nach seinem Namen. Hätten zwei Umspannwerke denselben Namen, würde der Name allein beide zusammenzählen. Das ist kein theoretisches Problem, wie die [nächste Seite](./identity) zeigt.

::: tip Zum Ausprobieren
Löschen Sie die Zeile mit `HAVING` und setzen Sie stattdessen `FILTER (?p > 100)` vor die letzte geschweifte Klammer. Jetzt sind es 19 Umspannwerke. In Stupet berücksichtigt die Abfrage nur die größere von zwei Lasten. Die Frage ist eine andere, und kein Fehler weist darauf hin.
:::

## Das Richtige zählen {#count-the-right-thing}

Eine Summe stimmt nur, wenn jedes Ding genau einmal darin vorkommt. Angenommen, Sie möchten die Last addieren und fragen gleichzeitig nach den Leistungsschaltern desselben Umspannwerks. Dann bekommt jede Last eine Zeile *für jeden Leistungsschalter*, und die Summe explodiert.

Deshalb vor dem Addieren die Zeilen ansehen: `GROUP BY` und die Summe entfernen und die ersten zehn Zeilen lesen. Kommt ein Objekt zweimal vor? Dann fragt die Abfrage nach zu viel auf einmal.

Weiter: [Wer da? Identität in CIM](./identity)
