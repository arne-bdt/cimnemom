---
original: "08000adc87c8"
---

# Nachbarn: mehrere Netze zusammenführen

Leistung macht an der Grenze nicht halt. Modelle schon. Svedala beschreibt nur Svedala, und der Nachbar Belgovia beschreibt nur Belgovia. Jetzt setzt jemand die Teile zusammen. Es ist ein Puzzle, und die Ränder müssen passen.

## Der vereinbarte Rand {#the-agreed-edge}

Die [Boundary](./boundaries) enthält die Punkte, an denen sich beide Seiten treffen. Der Trick ist der gemeinsame Identifikator. Beide Modelle verweisen auf denselben Knoten. Legt man die Triples zusammen, sind die beiden Leitungen verbunden. Klebstoff ist nicht nötig.

Die erste Frage ist schon bekannt: Hat jede Seite an jedem Punkt eine Leitung? Für die Grenze zwischen Svedala und Belgovia lautet die Antwort Ja. Es kann also weitergehen.

## Erzählen alle dieselbe Geschichte? {#does-everybody-tell-the-same-story}

Solange Svedala allein arbeitet, kennt es das Netz von Belgovia nicht. Es setzt an die Grenze eine Ersatzeinspeisung, `cim:EquivalentInjection`: „Der Rest der Welt nimmt hier so viel Leistung ab.“ Belgovia macht dasselbe von seiner Seite aus.

Was ein Netz verlässt, muss im anderen ankommen. Die beiden Werte müssen also gleich groß sein und entgegengesetzte Vorzeichen haben:

<cim-example src="boundary-balance.rq"></cim-example>

Die ersten beiden Punkte sind perfekt. Der dritte hat eine Differenz von 0,02 MW. Das ist nichts, und trotzdem ist es interessant: Die ersten beiden Zahlen wurden aufeinander abgestimmt, die dritte wahrscheinlich nicht.

In der Praxis sind die Differenzen viel größer, wenn die Einzelnetzmodelle ankommen, denn die beiden Seiten haben ihre Prognosen getrennt erstellt. Beim Zusammenführen müssen die Werte abgeglichen werden, bevor der Lastfluss des gesamten Netzes berechnet wird.

## Vor dem Zusammenführen {#before-you-merge}

- Verwenden alle Modelle dieselbe Version der Boundary und der gemeinsamen Daten? Dazu vergleicht man `md:Model.DependentOn` in den [Headern](./model-header).
- Beschreiben sie denselben Zeitpunkt? Dazu vergleicht man `md:Model.scenarioTime`.
- Beschreiben zwei Modelle dasselbe Objekt? Außerhalb der Boundary muss die Antwort Nein lauten. Die Prüfung dazu:

<cim-example src="shared-identifiers.rq"></cim-example>

Null Zeilen. Diesmal ist das genau, was wir wollen.

- Jedes Modell in seinem eigenen Graphen lassen. Wenn die Summe nicht stimmt, möchte man wissen, wen man anrufen muss.

*Quellen: ENTSO-E Boundary and Common Data Exchange Specification, Version 1.0.0; ENTSO-E CGM Building Process Implementation Guide, Version 2.0.*

Weiter: [Nur die Änderungen senden](./differences)
