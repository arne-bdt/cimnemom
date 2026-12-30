---
original: "1a58f2499f4f"
---

# Warum es CIM gibt

Das Licht bleibt an, weil viele Unternehmen dieselbe Rechnung machen: Was passiert, wenn diese Leitung ausfällt? Für die Antwort braucht man ein Modell des Netzes. Keine Zeichnung, sondern Daten, mit denen ein Computer rechnen kann.

Kein Unternehmen hat das ganze Modell. Strom überquert Grenzen, ohne zu fragen, und so verändert das Netz des Nachbarn die Flüsse im eigenen. Jeder braucht die Daten von allen anderen.

Jeder hat eine andere Software, und jede Software hat ihr eigenes Dateiformat. Bei zehn Programmen sind bis zu neunzig Konverter nötig, einer für jedes Paar und jede Richtung. Oder man einigt sich auf eine Sprache, und jedes Programm lernt nur diese eine.

Diese Sprache ist das **Common Information Model**, kurz CIM.

## Was CIM ist {#what-cim-is}

CIM ist ein Wörterbuch mit einer Grammatik. Es legt fest, welche Arten von Dingen es in einem Stromnetz gibt, zum Beispiel Leistungsschalter, Leitungen und Generatoren. Es legt fest, was man über jedes davon sagen kann und wie sie zusammenhängen.

Es sagt nicht, welches Netz Sie haben. Das ist Ihr Modell. CIM liefert nur die Wörter dafür.

Die Internationale Elektrotechnische Kommission (IEC) pflegt CIM. Das Modell umfasst viel mehr als dieses Buch: Verteilernetze, Zählerwesen, Anlagenverwaltung und Strommärkte haben eigene Teile.

## Was CGMES ist {#what-cgmes-is}

Ein Wörterbuch für alles ist zu groß für eine einzelne Aufgabe. Zwei Menschen können beide perfektes CIM sprechen und sich trotzdem nicht verstehen, weil einer einen Wert weggelassen hat, den der andere braucht.

Der **Common Grid Model Exchange Standard**, kurz CGMES, schließt diese Lücke für Übertragungsnetze. Er wählt die nötigen Teile von CIM aus und legt fest, welche Werte man liefern muss und wie man sie in Dateien verpackt. Die europäischen Übertragungsnetzbetreiber tauschen damit ihre Modelle aus. Ihr Verband ENTSO-E veröffentlicht dazu Leitfäden, Regeln und Testmodelle.

| Norm | Welche Frage sie beantwortet |
|---|---|
| IEC 61970-301 | Welche Klassen und Eigenschaften gibt es? Das ist der Kern von CIM. |
| IEC 61970-501 | Wie schreiben wir die Klassen und Eigenschaften als Schema auf (RDFS)? |
| IEC 61970-452 und 456 | Welche davon beschreiben die Betriebsmittel, und welche den berechneten Zustand? |
| IEC 61970-552 | Wie schreiben wir ein Modell als XML-Datei (CIMXML)? |
| IEC 61970-600-1 und 600-2 | Welche Teile tauschen wir aus, und nach welchen Regeln? Das ist CGMES. |

Die Version ist wichtig. Dieses Buch verwendet CGMES 3.0, das auf Version 17 von CIM aufbaut. Viele echte Dateien verwenden noch CGMES 2.4.15, das auf CIM 16 aufbaut. Die Ideen sind dieselben, aber manche Namen sind anders.

## Wer es verwendet {#who-uses-it}

- **Netzbetreiber** beschreiben ihr eigenes Netz und geben das Modell an andere weiter.
- **Regionale Koordinierungszentren** fügen die Modelle vieler Betreiber zusammen und suchen nach gefährlichen Situationen, bevor sie eintreten.
- **Netzplaner** fragen, wie das Netz in zehn Jahren aussehen wird.
- **Softwareentwickler** lesen und schreiben das alles. Vielleicht sind sie der Grund, warum Sie hier sind.

## Warum in diesem Buch Abfragen stehen {#why-this-book-has-queries-in-it}

CIM-Modelle sind in RDF geschrieben, einer allgemeinen Sprache für Fakten im Web. Das ist eine gute Nachricht: Für RDF gibt es Standardwerkzeuge, und denen ist es egal, ob die Fakten von Büchern oder von Transformatoren handeln.

- **SPARQL** stellt Fragen: *Welche Leitungen gehen von diesem Umspannwerk ab?*
- **SHACL** prüft Regeln: *Hat jeder Leistungsschalter zwei Seiten?*

Der größte Teil dieses Buches handelt von SPARQL. Die Regeln kommen [gegen Ende](./validate-the-breakers), wenn klar ist, was sie prüfen sollen.

Noch müssen Sie nichts davon glauben. Sehen wir uns ein Netz an.

*Quellen: IEC 61970-301, IEC 61970-552 und IEC 61970-600; ENTSO-E CIM-based Network Model Management Implementation Guide, Version 1.0.*

Weiter: [Das ist Svedala](./meet-svedala)
