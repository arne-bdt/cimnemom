---
original: "8ab37250fae1"
---

# Nachbarn: mehrere Netze zusammenführen

Strom macht an der Grenze nicht halt, Modelle schon. Svedala beschreibt nur Svedala, und der Nachbar Belgovia beschreibt nur Belgovia. Jetzt setzt jemand die Teile zusammen. Das ist wie bei einem Puzzle: Die Ränder müssen passen.

## Der vereinbarte Rand {#the-agreed-edge}

Die [Boundary](./boundaries) enthält die Punkte, an denen sich beide Seiten treffen. Der Trick dabei ist der gemeinsame Identifikator: Beide Modelle verweisen auf denselben Knoten. Legt man die Triples zusammen, sind die beiden Leitungen verbunden, ganz ohne Klebstoff.

Die erste Frage [kennen Sie schon](./boundaries#does-everybody-show-up): Hat jede Seite an jedem Punkt eine Leitung? An der Grenze zwischen Svedala und Belgovia ist das der Fall. Es kann also weitergehen.

## Sagen alle dasselbe? {#does-everybody-tell-the-same-story}

Solange Svedala allein arbeitet, kennt es das Netz von Belgovia nicht. Deshalb setzt es an die Grenze eine Ersatzeinspeisung, `cim:EquivalentInjection`: „Der Rest der Welt nimmt hier so viel Leistung ab.“ Belgovia macht dasselbe von seiner Seite aus.

Was ein Netz verlässt, muss im anderen ankommen. Die beiden Werte müssen also gleich groß sein und entgegengesetzte Vorzeichen haben:

<cim-example src="boundary-balance.rq"></cim-example>

An den ersten beiden Punkten passt alles perfekt. Am dritten bleibt eine Differenz von 0,02 MW. Das ist so gut wie nichts, aber trotzdem aufschlussreich: Die ersten beiden Werte wurden aufeinander abgestimmt, der dritte wahrscheinlich nicht.

In der Praxis sind die Differenzen anfangs viel größer, denn die beiden Seiten haben die Prognosen für ihre Einzelnetzmodelle getrennt erstellt. Beim Zusammenführen muss man die Werte deshalb abgleichen, bevor man den Lastfluss des gesamten Netzes berechnet.

## Vor dem Zusammenführen {#before-you-merge}

- Welche Version der Boundary und der gemeinsamen Daten verwenden Sie? Sie brauchen eine offizielle Version für alle Modelle. In den Headern können verschiedene Versionen stehen, und [das ist normal](#the-boundary-is-an-exception).
- Beschreiben sie denselben Zeitpunkt? Vergleichen Sie `md:Model.scenarioTime`.
- Beschreiben zwei Modelle dasselbe Objekt? Außerhalb der Boundary darf das nicht vorkommen. Prüfen Sie es nach:

<cim-example src="shared-identifiers.rq"></cim-example>

Null Zeilen. Ausnahmsweise ist das genau das, was wir sehen wollen.

- Lassen Sie jedes Modell in seinem eigenen Graphen. Wenn die Summe nicht stimmt, wollen Sie wissen, wen Sie anrufen müssen.

## Die Ausnahme: die Boundary {#the-boundary-is-an-exception}

Normalerweise führt `md:Model.DependentOn` Sie zu genau dem Modell, das Sie brauchen. Auf der [Seite über die Header](./model-header) gehen wir diesen Weg Schritt für Schritt. Für die Boundary ist die Regel gelockert.

Der Grund ist der Alltag: Eine neue Version der Boundary ist nicht bei allen Betreibern am selben Tag im Einsatz. Im Header von Svedala kann also noch die alte Version stehen, während Belgovia schon die neue verwendet. Beide Header sagen die Wahrheit, nämlich welche Boundary beim Erstellen des Modells verwendet wurde.

In einem zusammengeführten Netz kann es aber von jeder Boundary nur eine Version geben. Deshalb nimmt man beim Zusammenführen die offizielle Version, die zum Szenariozeitpunkt gilt, egal was in den Headern steht. Eine abweichende Version im Header ist kein Grund, ein Modell abzulehnen.

Es kommt auf den Inhalt an: Enthält die offizielle Boundary jeden Knoten, den die Modelle verwenden? Fehlt einer, führt die Leitung dieses Modells ins Leere.

Bei den gemeinsamen Daten ist es ähnlich. Enthält ein Modell eine Kopie davon, gilt trotzdem die offizielle gemeinsame Datei.

*Quellen: ENTSO-E Boundary and Common Data Exchange Specification, Version 1.0.0; ENTSO-E CGM Building Process Implementation Guide, Version 2.0.*

Weiter: [Nur die Änderungen senden](./differences)
