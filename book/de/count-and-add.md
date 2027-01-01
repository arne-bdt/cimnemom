---
original: "bd47fe8c70f9"
---

# Zählen und addieren

Aus einer Liste mit 439 Leistungsschaltern erfährt man wenig. Interessanter sind Fragen wie „Wie viele sind offen?“ oder „Wie viel Leistung braucht jede Stadt?“. Dafür muss eine Abfrage Zeilen zu Gruppen zusammenfassen.

## Eine Zeile für jede Gruppe {#one-row-for-each-group}

Jeder Leistungsschalter hat in SSH einen Schaltzustand. Zählen wir die offenen und die geschlossenen:

<cim-example src="breaker-states.rq"></cim-example>

Lesen Sie die Abfrage von innen nach außen:

1. Das Muster findet 439 Zeilen, eine für jeden Leistungsschalter.
2. `BIND` berechnet für jede Zeile einen neuen Wert und gibt ihm einen Namen. Hier macht `IF` aus `true` oder `false` ein Wort.
3. `GROUP BY ?position` fasst die Zeilen mit demselben Wort zusammen.
4. `COUNT(?breaker)` zählt die Zeilen jeder Gruppe.

Nach `GROUP BY` sind nur noch die Gruppen da. `SELECT` kann also nur noch zeigen, wonach Sie gruppieren und was aus der ganzen Gruppe berechnet wird. Ein einzelner Leistungsschalter ist nicht mehr zu sehen.

::: tip Zum Ausprobieren
Fügen Sie `?breaker` in die Zeile mit `SELECT` ein. Die Abfrage bricht mit einem Fehler ab, denn die Gruppe „closed“ (geschlossen) hat 375 Leistungsschalter. Welcher davon soll es denn sein?
:::

Neben `COUNT` gibt es `SUM`, `AVG`, `MIN` und `MAX`. Sie funktionieren alle gleich.

## Megawatt addieren {#add-the-megawatts}

Die Leistung einer Last steht in SSH, der Weg zu ihrem Umspannwerk in EQ. Welche Umspannwerke nehmen mehr als 500 MW ab?

<cim-example src="load-per-substation.rq"></cim-example>

Hällan braucht so viel wie eine Großstadt. Alle anderen auf der Liste brauchen viel weniger.

Zwei Dinge sind hier neu:

- **`HAVING`** ist ein Filter für Gruppen. `FILTER` sieht sich jede Zeile einzeln an, bevor addiert wird, und kann die Summe deshalb nicht kennen. `HAVING` kommt danach an die Reihe und sieht sich die Gruppe an.
- **`SUM(?p)`** addiert die Zahlen jeder Gruppe. Das klappt, weil die Werte in unseren Daten Zahlen sind und kein Text. Die letzten Stellen können in einem anderen Werkzeug abweichen. Warum, steht in [Zahlen, die lügen](./numbers#never-ask-floats-for-equality).

Die Abfrage gruppiert nach `?s`, dem Umspannwerk selbst, und zusätzlich nach seinem Namen. Würde sie nur nach dem Namen gruppieren, landeten zwei Umspannwerke, die gleich heißen, in einer gemeinsamen Summe. Das ist kein theoretisches Problem, wie die [nächste Seite](./identity) zeigt.

::: tip Zum Ausprobieren
Löschen Sie die Zeile mit `HAVING` und setzen Sie stattdessen `FILTER (?p > 100)` vor die letzte geschweifte Klammer. Jetzt sind es 19 Umspannwerke. In Stupet zählt allerdings nur noch die größere von zwei Lasten. Sie haben eine andere Frage gestellt, und keine Fehlermeldung weist Sie darauf hin.
:::

## Das Richtige zählen {#count-the-right-thing}

Eine Summe stimmt nur, wenn jedes Ding genau einmal darin vorkommt. Angenommen, Sie möchten die Lasten addieren und fragen gleichzeitig nach den Leistungsschaltern desselben Umspannwerks. Dann bekommt jede Last eine Zeile *für jeden Leistungsschalter*, und die Summe explodiert.

Sehen Sie sich deshalb die Zeilen an, bevor Sie addieren: Entfernen Sie `GROUP BY` und die Summe und lesen Sie die ersten zehn Zeilen. Kommt ein Objekt zweimal vor? Dann fragt die Abfrage nach zu viel auf einmal.

Weiter: [Wer da? Identität in CIM](./identity)
