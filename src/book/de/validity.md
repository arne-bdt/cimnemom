---
original: "997bf999db7d"
---

# Was heißt hier „gültig“?

„Die Datei ist gültig.“ Ein beruhigender Satz, bis jemand fragt: gültig wonach?

Denken Sie an einen Brief. Rechtschreibung und Grammatik können stimmen, die Aussage kann sinnvoll sein, und trotzdem kann alles gelogen sein. Bei Netzmodellen ist es genauso. Arbeiten wir uns Stufe für Stufe nach oben.

Svedala ist für diese Seite zu gut gemacht. Deshalb haben wir uns Hammarvattnet vorgenommen und es beschädigt. **Die Fehler in Hammarvattnet stammen von uns** und gehören nicht zu den Daten von ENTSO-E.

## Stufe 1: Sind die Werte da? {#step-1-are-the-values-there}

Ist jeder Pflichtwert vorhanden? Steht eine Zahl, wo eine Zahl stehen muss? ENTSO-E veröffentlicht solche Regeln für jedes Profil.

<cim-example src="required-values.ttl"></cim-example>

Ein Leistungsschalter hat keine Normalstellung. Bei einem anderen steht „closed“ (geschlossen), wo das Profil „true“ oder „false“ verlangt. Ein Mensch versteht das. Ein Programm nicht, und genau dafür gibt es einen Standard.

## Stufe 2: Passen die Teile zusammen? {#step-2-do-the-pieces-fit}

Nun geht es um Verbindungen. Hat ein Leistungsschalter zwei Seiten? Führt jedes Terminal zu einem Knoten, den es gibt?

<cim-example src="connections.ttl"></cim-example>

Beim zweiten Befund ist Vorsicht nötig. Der Knoten fehlt in *diesen* Daten. Steht er im Boundary-Modell, ist alles in Ordnung, und wir haben nur zu wenige Daten in die Prüfung einbezogen. Sobald ein Verweis in ein anderes Profil führt, muss man zuerst entscheiden, welche Graphen zur Prüfung gehören.

## Auch die Grenze braucht eine Prüfung {#the-border-needs-a-check-too}

Eine [Boundary](./boundaries) ist ein Modell wie jedes andere. Diese Prüfung verwendet die echten, unveränderten Daten. Hat jeder Punkt einen Knoten und eine Grenze? Sind die beiden Seiten einer Grenze verschieden?

<cim-example src="boundary-rules.ttl"></cim-example>

Alle Punkte sind vollständig. Aber eine Grenze hat auf beiden Seiten den Ländercode `EH`, obwohl ihr Name Espheim und Svedala nennt. Das ist ein kleiner Ausrutscher in den veröffentlichten Testdaten. Keine Berechnung braucht den Code, also beschwert sich auch keine.

In der Liste der Graphen unter dem Beispiel stehen nur die Boundaries. Um die Betriebsmittel wie in Stufe 2 auf fehlende Knoten zu prüfen, trägt man dort die Betriebsmittel *und* die Boundaries ein.

## Stufe 3: Kann das stimmen? {#step-3-can-this-be-true}

Das Modell ist vollständig und verbunden. Ist es auch plausibel?

<cim-example src="plausible-values.ttl"></cim-example>

Die Regel stammt aus dem Vokabular von CGMES: Seite 1 eines Transformators hat die höchste Spannung. Wir haben die beiden Spannungen unseres Transformators vertauscht, also schlägt die Regel an.

Diese Regel sieht anders aus als die anderen. Mit dem einfachen Wortschatz von SHACL prüft man immer nur einen Wert, aber hier vergleichen wir die Werte von zwei Objekten. Deshalb enthält die Regel eine SPARQL-Abfrage. Man liest sie so:

- `sh:sparql` sagt: Die Regel ist eine Abfrage. Der Text der Abfrage folgt nach `sh:select`.
- `$this` ist das Objekt, das die Regel gerade prüft. `sh:targetClass` liefert alle diese Objekte, eines nach dem anderen.
- **Jede Zeile des Ergebnisses ist ein Fehler.** Die Abfrage beschreibt also den falschen Fall und nicht den richtigen. Keine Zeile heißt: alles in Ordnung.
- Die Abfrage ist ein eigener Text, deshalb hat sie eigene Zeilen mit `PREFIX`. Veröffentlichte Regeln verwenden dafür oft `sh:prefixes`. Viele liefern auch `?value`, und der Bericht zeigt dann diesen Wert.

Nun eine eigene Regel, für das echte Svedala. Die Reaktanz einer Freileitung liegt normalerweise deutlich unter 1 Ohm pro Kilometer. Sind die [zehn Meter der Leitung CL13](./dictionary#values-and-their-units) sinnvoll?

<cim-example src="line-length.ttl"></cim-example>

Sind sie nicht, und CL13 ist nicht allein: 90 von 97 Leitungen fallen durch. Alle Leitungen innerhalb von Svedala sind angeblich 0,01 km lang. Eine echte Länge haben nur die sieben Leitungen zu den Nachbarn. Die 0,01 muss ein Platzhalter sein. Die Lastflussberechnung braucht die Länge nicht, deshalb hat es niemand bemerkt, oder es war niemandem wichtig. Aber ein Programm, das aus diesem Wert die Kosten einer Leitung berechnet, hat ein Problem.

Die Regel ist nur eine Warnung. SHACL kennt drei Schweregrade: `sh:Violation` (Verletzung), `sh:Warning` (Warnung) und `sh:Info` (Hinweis). Die erste Spalte der Tabelle zeigt den Schweregrad. Nutzen Sie diese Abstufung. Wenn alles ein Fehler ist, sieht bald niemand mehr hin.

## Stufe 4: Lässt sich das berechnen? {#step-4-does-it-calculate}

Ein Modell kann jede Shape bestehen, und die Lastflussberechnung findet trotzdem keine Lösung. Oder sie findet eine mit 40 kV in einem 135-kV-Netz. Keine Shape ersetzt die Berechnung.

Für den Aufbau des gemeinsamen Netzmodells hat ENTSO-E alle diese Fragen in acht Ebenen geordnet. Die Regeln im zugehörigen Dokument gelten für CGMES 2.4, aber die Reihenfolge ist für jede Version sinnvoll:

| Ebene | Frage |
|---|---|
| 1 | Ist der Dateiname richtig? |
| 2 | Sind Syntax und Header richtig? |
| 3 | Ist jede Datei für sich richtig? |
| 4 | Lassen sich die Dateien zusammensetzen? |
| 5 | Stimmen die Profile miteinander überein? |
| 6 | Sind die Werte plausibel? |
| 7 | Sind sich die Nachbarn einig? |
| 8 | Konvergiert die Lastflussberechnung, und ist das Ergebnis plausibel? |

Die Reihenfolge spart Zeit. Niemand braucht eine Lastflussberechnung für eine Datei ohne Header.

## Die Regel, die nichts sieht {#the-rule-that-sees-nothing}

Diese Shape fragt jeden `cim:Switch` nach seiner Normalstellung. Wir wissen, dass ein Leistungsschalter keine hat. Findet die Shape ihn?

<cim-example src="switch-shape.ttl"></cim-example>

Keine Befunde, und das stimmt nicht. Diese Falle kennen Sie von den [Klassen](./classes): Nichts in den Daten sagt, dass ein Leistungsschalter ein Schalter ist. Nach dem SHACL-Standard gilt eine Shape auch für alle Unterklassen, aber nur, wenn der Klassenbaum in den geprüften Daten steht.

::: tip Zum Ausprobieren
Ergänzen Sie ` cgmes:schema:EQ` in der Liste der Graphen. Jetzt kennt die Regel den Baum, und sie findet den Leistungsschalter.
:::

Nicht alle Werkzeuge machen das gleich. Die Shapes, die ENTSO-E für CGMES 3.0 veröffentlicht, umgehen die Frage und nennen jede Klasse: `sh:targetClass cim:Breaker, cim:Disconnector, …`. Die Liste ist länger, und sie funktioniert überall. Aber jemand muss dafür sorgen, dass sie vollständig bleibt.

## Woher weiß man, welche Graphen nötig sind? {#who-tells-you-which-graphs}

Schon dreimal hat eine Prüfung mehr Daten gebraucht als zuerst gedacht: die Schaltzustände, die Boundary und den Klassenbaum. Jedes Mal musste das jemand wissen. Ein Programm kann es nicht erraten, und wenn ein Graph fehlt, gibt es oft nicht einmal eine Fehlermeldung. Das Profil selbst braucht also ein Etikett, auf dem steht: „Wer mich verstehen will, braucht auch diese hier.“

Für solche Etiketten gibt es ein Vokabular. Das W3C hat es 2019 veröffentlicht, und sein Kurzname ist DX-PROF. ENTSO-E liefert schon jetzt für jedes Profil von CGMES 3.0 eine kleine Datei in dieser Form. Auch das ist RDF, also genügt eine Abfrage:

<cim-example src="profile-needs.rq"></cim-example>

SSH baut auf EQ auf, die Ergebnisse der Lastflussberechnung sogar auf drei Profilen. Die Betriebsmittel stehen für sich allein.

Dieselbe Datei zählt auch auf, was zu einem Profil gehört, und gibt jedem Teil eine Rolle. `vocabulary` ist das Wörterbuch mit dem Klassenbaum, der uns gerade gefehlt hat. `constraints` und `validation` sind Dateien mit SHACL-Regeln.

<cim-example src="profile-files.rq"></cim-example>

Damit kommt ein Programm allein zurecht. Man sagt nur „Prüfe dieses SSH“, und es findet die Regeln, sieht, dass es auch EQ braucht, und lädt die beiden Wörterbücher.

::: warning Noch ist nicht alles da
- **Die Boundary fehlt.** Die Beschreibung von EQ nennt kein anderes Profil. Vor dem verlorenen Knoten aus Stufe 2 warnt also niemand.
- **Auch die Profile der Network Codes haben Beschreibungen**, zum Beispiel für Ausfälle und Entlastungsmaßnahmen. Aber Stand Dezember 2026 sagt keine davon, welche anderen Profile sie braucht. Ein Ausfall ohne sein Netz ist nur die halbe Geschichte.
- **Auf dem Etikett stehen Profile, keine Dateien.** Es sagt „EQ“, aber nicht, wessen EQ und für welche Stunde. Dafür braucht man weiterhin den [Modell-Header](./model-header).
:::

Trotzdem stimmt die Richtung. Die ENTSO-E-Spezifikation für Metadaten erwartet, dass der Header eines Datasets die Beschreibung seines Profils nennt. Der Empfänger weiß dann, welche Regeln gelten, ohne dass ihm jemand eine Liste per E-Mail schickt. Solange die Beschreibungen Lücken haben, sind sie ein guter Anfang, mehr nicht. Fragen Sie also weiterhin: Sind wirklich alle Daten da?

## Was keine Regel finden kann {#what-no-rule-can-find}

Im Modell ist ein Leistungsschalter geschlossen, draußen in der Anlage ist er offen. Trotzdem ist das Modell auf allen acht Ebenen gültig. Es ist nur falsch. Gültig heißt „hält diese Regeln ein“. Es heißt nie „wahr“.

Und wenn eine Prüfung keine Probleme meldet, bleibt noch eine Frage: Hat sie überhaupt etwas geprüft?

*Quellen: ENTSO-E Quality of CGMES Datasets and Calculations, Version 4.1.4, für die Ebenen; ENTSO-E Application Profiles, Version 3.0.2, für die Bedingungen und die Beschreibungen der Profile; ENTSO-E Network Code Application Profile Library; ENTSO-E Metadata for Dataset and Distribution Specification, Version 2.4.0; W3C, [The Profiles Vocabulary](https://www.w3.org/TR/dx-prof/), eine Working Group Note von 2019.*

Weiter: [Das SPARQL-Kochbuch](./cookbook)
