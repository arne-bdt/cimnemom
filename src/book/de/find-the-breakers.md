---
original: "e5cea15ff6b3"
---

# Leistungsschalter finden

Jetzt schreiben Sie selbst Abfragen. Wir fangen klein an: Wie heißen die Leistungsschalter von Svedala?

<cim-example src="first-query.rq"></cim-example>

Eine SPARQL-Abfrage ist ein Muster, in dem etwas fehlt, wie bei einem Lückentext. Sie schreiben Triples, und wo Sie die Antwort nicht kennen, setzen Sie eine Variable mit einem Fragezeichen ein.

- `?breaker a cim:Breaker` passt auf jedes Ding, das ein Leistungsschalter ist. Das kleine Wort `a` heißt „ist ein“.
- `?breaker cim:IdentifiedObject.name ?name` holt den Namen dazu. Weil vorn dieselbe Variable steht, muss es auch derselbe Leistungsschalter sein.
- `SELECT` legt fest, welche Variablen Sie sehen möchten. `ORDER BY` sortiert, und `LIMIT` macht nach zehn Zeilen Schluss.

::: tip Zum Ausprobieren
Entfernen Sie die Zeile mit `LIMIT`. Das Buch zeigt höchstens 100 Zeilen, deshalb sind nicht alle 439 Leistungsschalter zu sehen. Um sie zu zählen, ändern Sie `SELECT ?name` in `SELECT (COUNT(?name) AS ?n)` und entfernen auch `ORDER BY ?name`.
:::

## Wo steht der Schalter, und ist er offen? {#which-substation-and-is-it-open}

Eine Liste von Namen allein hilft nicht viel. Nehmen wir zwei Umspannwerke, Hammarvattnet und Storfors, und fragen auch nach dem Schaltzustand.

<cim-example src="breakers.rq"></cim-example>

In Hammarvattnet sind alle Leistungsschalter geschlossen. In Storfors ist einer offen. [Den sollten Sie sich merken](./switch-state).

Ein Leistungsschalter kennt sein Umspannwerk nicht. Er kennt nur den Container, in dem er liegt, und dieser Container ist eine Spannungsebene. Die Spannungsebene kennt das Umspannwerk. Die Abfrage geht beide Schritte in einer Zeile:

```sparql
cim:Equipment.EquipmentContainer/cim:VoltageLevel.Substation ?s
```

Das Zeichen `/` bedeutet „und dann weiter zu“. Eine solche Kette nennt man Property Path.

Das letzte Muster schaut in einen zweiten Graphen. Der Leistungsschalter steht in EQ, sein Schaltzustand in SSH. Die Variable `?b` verbindet beide.

`VALUES` gibt der Abfrage eine Liste vor, mit der sie beginnt. Deshalb ist sie auch so schnell: Sie sieht sich nur zwei Umspannwerke an und nicht alle 56.

Auch das Semikolon ist eine Abkürzung. Es bedeutet „und dasselbe Subjekt hat auch …“.

## Die Umspannwerke, die verschwinden {#the-substations-that-disappear}

Wie viele Leistungsschalter hat jedes Umspannwerk?

<cim-example src="breakers-per-substation.rq"></cim-example>

`GROUP BY` bildet eine Zeile für jedes Umspannwerk, und `COUNT` zählt dessen Leistungsschalter. Beides erklärt die [nächste Seite](./count-and-add). Hier interessieren uns die Zahlen.

Viele kleine Stationen haben gar keinen. Dass sie trotzdem in der Liste stehen, liegt an dem Wort `OPTIONAL`. Es bedeutet: Ergänze das, wenn es geht, aber behalte die Zeile auf jeden Fall.

::: tip Zum Ausprobieren
Entfernen Sie `OPTIONAL` samt den geschweiften Klammern, aber lassen Sie die beiden Zeilen dazwischen stehen. Die kleinste Zahl in der Liste ist jetzt 2. Die Stationen ohne Leistungsschalter sind weg, und niemand hat Sie gewarnt.
:::

Das ist die häufigste Überraschung in SPARQL: Ein Muster ohne Treffer ist kein Fehler. Die Zeile fehlt einfach.

Weiter: [Zählen und addieren](./count-and-add)
