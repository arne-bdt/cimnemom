---
original: "560d8c85e37b"
---

# Leistungsschalter finden

Jetzt schreiben Sie selbst Abfragen. Wir fangen klein an: Wie heißen die Leistungsschalter von Svedala?

<cim-example src="first-query.rq"></cim-example>

Eine SPARQL-Abfrage ist ein Muster mit Lücken. Man schreibt Triples, und wo man die Antwort nicht kennt, steht eine Variable mit einem Fragezeichen.

- `?breaker a cim:Breaker` passt auf jedes Ding, das ein Leistungsschalter ist. Das kleine Wort `a` heißt „ist ein“.
- `?breaker cim:IdentifiedObject.name ?name` passt auf seinen Namen. Es ist dieselbe Variable, also muss es derselbe Leistungsschalter sein.
- `SELECT` sagt, welche Variablen man sehen möchte. `ORDER BY` sortiert, und `LIMIT` hört nach zehn Zeilen auf.

::: tip Zum Ausprobieren
Entfernen Sie die Zeile mit `LIMIT`. Das Buch zeigt höchstens 100 Zeilen, deshalb sind nicht alle 439 Leistungsschalter zu sehen. Um sie zu zählen, ändern Sie `SELECT ?name` in `SELECT (COUNT(?name) AS ?n)` und entfernen auch `ORDER BY ?name`.
:::

## Welches Umspannwerk, und ist er offen? {#which-substation-and-is-it-open}

Eine Liste von Namen hilft wenig. Nehmen wir unsere beiden Lieblings-Umspannwerke und fragen auch nach dem Schaltzustand.

<cim-example src="breakers.rq"></cim-example>

In Hammarvattnet sind alle Leistungsschalter geschlossen. In Storfors ist einer offen. [Den sollte man sich merken](./switch-state).

Ein Leistungsschalter kennt sein Umspannwerk nicht. Er kennt nur den Container, in dem er liegt, und dieser Container ist eine Spannungsebene. Die Spannungsebene kennt das Umspannwerk. Die Abfrage geht beide Schritte in einer Zeile:

```sparql
cim:Equipment.EquipmentContainer/cim:VoltageLevel.Substation ?s
```

Das Zeichen `/` bedeutet „und dann weiter zu“. Das nennt man einen Property Path.

Das letzte Muster schaut in einen zweiten Graphen. Der Leistungsschalter steht in EQ, sein Schaltzustand in SSH. Die Variable `?b` verbindet beide.

`VALUES` gibt der Abfrage eine Liste, mit der sie beginnt. Deshalb ist diese Abfrage auch schnell: Sie betrachtet zwei Umspannwerke und nicht 56.

Das Semikolon ist ebenfalls eine Abkürzung. Es bedeutet „und dasselbe Subjekt hat auch …“.

## Die Umspannwerke, die verschwinden {#the-substations-that-disappear}

Wie viele Leistungsschalter hat jedes Umspannwerk?

<cim-example src="breakers-per-substation.rq"></cim-example>

`GROUP BY` bildet eine Zeile für jedes Umspannwerk, und `COUNT` zählt dessen Leistungsschalter. Beides erklärt die [nächste Seite](./count-and-add). Hier geht es um die Zahlen.

Viele kleine Stationen haben überhaupt keinen. Sie stehen nur wegen des Wortes `OPTIONAL` in der Liste. Es bedeutet: Ergänze das, wenn möglich, aber behalte die Zeile in jedem Fall.

::: tip Zum Ausprobieren
Entfernen Sie `OPTIONAL` samt seinen geschweiften Klammern und behalten Sie die beiden Zeilen darin. Die kleinste Zahl in der Liste ist jetzt 2. Die Stationen ohne Leistungsschalter sind weg, und niemand hat etwas gesagt.
:::

Das ist die häufigste Überraschung in SPARQL. Ein Muster ohne Treffer ist kein Fehler. Die Zeile ist einfach nicht da.

Weiter: [Zählen und addieren](./count-and-add)
