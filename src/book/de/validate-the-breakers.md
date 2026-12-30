---
original: "309647c3c5f0"
---

# Leistungsschalter prüfen

Bisher haben Sie selbst nach Problemen gesucht. Sie haben eine Tabelle gelesen und gemerkt, dass etwas merkwürdig ist. Eine Maschine wundert sich nicht. Sie braucht eine Regel.

SHACL ist eine Sprache für solche Regeln. Eine Regel heißt Shape. Diese Shape sagt: Jeder Leistungsschalter hat genau einen Wert für `cim:Switch.open`, und der Wert ist wahr oder falsch.

<cim-example src="breaker-shape.ttl"></cim-example>

Keine Befunde. Alle 439 Leistungsschalter von Svedala halten die Regel ein.

## Die Shape lesen {#read-the-shape}

- `sh:targetClass cim:Breaker`: Prüfe jeden Leistungsschalter.
- `sh:path cim:Switch.open`: Betrachte diese Eigenschaft.
- `sh:minCount 1` und `sh:maxCount 1`: Es muss genau einen Wert geben.
- `sh:datatype xsd:boolean`: Er muss wahr oder falsch sein.
- `sh:message`: Melde diesen Text, wenn etwas nicht stimmt.

Unter der Shape steht eine Liste von Graphen. Die Regel sieht nur die Daten in diesen Graphen, und sie sieht sie als einen einzigen. Zwei brauchen wir: EQ und SSH. Hier wussten wir das. Wie ein Programm es herausfinden kann, kommt [später](./validity#who-tells-you-which-graphs).

## Kaputt machen {#break-it}

Eine Prüfung, die nichts findet, ist langweilig und verdächtig. Funktioniert sie überhaupt? Ändern Sie etwas und finden Sie es heraus.

- Ändern Sie `cim:Switch.open` in `cim:Switch.opne`. Jetzt fällt jeder Leistungsschalter durch. Die Shape kann nicht wissen, dass das ein Tippfehler war. Sie sieht nur, dass niemand einen Wert für diese Eigenschaft hat. Die Tabelle zeigt das Objekt, das die Regel verletzt (den Fokusknoten), die Art der Regel und die Eigenschaft.
- Zurücksetzen. Ändern Sie `cim:Breaker` in `cim:Braker`. Keine Befunde. Das ist die gefährliche Variante desselben Tippfehlers: Eine Shape, die nichts prüft, ist immer zufrieden.
- Zurücksetzen. Entfernen Sie `cgmes:model:SSH` aus der Liste der Graphen. Wieder fällt jeder Leistungsschalter durch. Die Daten sind in Ordnung, aber die Regel sieht sie nicht.

Der zweite Fall ist der Grund für eine gute Gewohnheit: jede neue Regel mit Daten testen, die durchfallen müssen.

Weiter: [Was heißt hier „gültig“?](./validity)
