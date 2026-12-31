---
original: "24ba1ad6e537"
---

# Warum es CIM gibt

Dass das Licht nicht ausgeht, liegt auch daran, dass viele Unternehmen immer wieder dasselbe durchrechnen: Was passiert, wenn diese Leitung ausfällt? Um das zu beantworten, braucht man ein Modell des Netzes. Keine Zeichnung, sondern Daten, mit denen ein Computer rechnen kann.

Nur hat kein Unternehmen das ganze Modell. Strom fragt nicht um Erlaubnis, bevor er über eine Grenze fließt, und so verändert das Netz des Nachbarn auch die Flüsse im eigenen. Jeder braucht also die Daten aller anderen.

Nun arbeitet jeder mit seiner eigenen Software, und im Lauf der Jahre haben sich eine Handvoll Dateiformate verbreitet. Man kann das eine ins andere umwandeln, nur beschreiben sie nicht alle dasselbe. Das eine Format kennt jeden Schalter, das andere nur die Knoten, die bei geschlossenen Schaltern übrig bleiben. Unterwegs geht also etwas verloren, und die Partner müssen sich über die Einzelheiten jedes Mal neu verständigen. Oder man einigt sich auf eine gemeinsame Sprache, die für all das Wörter hat. Dann lernt jedes Programm diese eine.

Diese Sprache ist das **Common Information Model**, kurz CIM.

## Was CIM ist {#what-cim-is}

CIM ist ein Wörterbuch mit Grammatik. Darin steht, welche Arten von Dingen es in einem Stromnetz gibt, zum Beispiel Leistungsschalter, Leitungen und Generatoren, was man über sie sagen kann und wie sie zusammenhängen.

Wie Ihr Netz aussieht, steht nicht darin. Das beschreibt Ihr Modell, und CIM liefert die Wörter dafür.

Gepflegt wird CIM von der Internationalen Elektrotechnischen Kommission (IEC). Es umfasst viel mehr, als in dieses Buch passt: Für Verteilernetze, Zählerwesen, Anlagenverwaltung und Strommärkte gibt es eigene Teile.

## Was CGMES ist {#what-cgmes-is}

Für eine einzelne Aufgabe ist ein Wörterbuch für alles zu groß. Zwei Menschen können perfekt CIM sprechen und sich trotzdem nicht verstehen, weil der eine einen Wert weglässt, den der andere braucht.

Der **Common Grid Model Exchange Standard**, kurz CGMES, löst dieses Problem für Übertragungsnetze. Er wählt die nötigen Teile von CIM aus und legt fest, welche Werte man liefern muss und wie man sie in Dateien verpackt. Die europäischen Übertragungsnetzbetreiber tauschen damit ihre Modelle aus. Ihr Verband ENTSO-E veröffentlicht dazu Leitfäden, Regeln und Testmodelle.

| Norm | Welche Frage sie beantwortet |
|---|---|
| IEC 61970-301 | Welche Klassen und Eigenschaften gibt es? Das ist der Kern von CIM. |
| IEC 61970-501 | Wie schreiben wir die Klassen und Eigenschaften als Schema auf (RDFS)? |
| IEC 61970-452 und 456 | Welche davon beschreiben die Betriebsmittel, und welche den berechneten Zustand? |
| IEC 61970-552 | Wie schreiben wir ein Modell als XML-Datei (CIMXML)? |
| IEC 61970-600-1 und 600-2 | Welche Teile tauschen wir aus, und nach welchen Regeln? Das ist CGMES. |

Auf die Version kommt es an. Dieses Buch verwendet CGMES 3.0, das auf Version 17 von CIM aufbaut. In der Praxis begegnet Ihnen noch oft CGMES 2.4.15, das auf CIM 16 aufbaut. Die Ideen sind dieselben, nur heißt manches anders.

## Wer damit arbeitet {#who-uses-it}

- **Netzbetreiber** beschreiben ihr eigenes Netz und geben das Modell an andere weiter.
- **Regionale Koordinierungszentren** fügen die Modelle vieler Betreiber zusammen und erkennen gefährliche Situationen, bevor sie eintreten.
- **Netzplaner** fragen, wie das Netz in zehn Jahren aussehen wird.
- **Softwareentwickler** sorgen dafür, dass Programme das alles lesen und schreiben können. Vielleicht sind Sie ja genau deshalb hier.

## Warum dieses Buch voller Abfragen steckt {#why-this-book-has-queries-in-it}

CIM-Modelle sind in RDF geschrieben, einer allgemeinen Sprache für Fakten im Web. Das ist eine gute Nachricht: Für RDF gibt es Standardwerkzeuge, und denen ist es egal, ob die Fakten von Büchern oder von Transformatoren handeln.

- **SPARQL** stellt Fragen: *Welche Leitungen gehen von diesem Umspannwerk ab?*
- **SHACL** prüft Regeln: *Hat jeder Leistungsschalter zwei Seiten?*

In diesem Buch geht es vor allem um SPARQL. Die Regeln kommen erst [gegen Ende](./validate-the-breakers), wenn klar ist, was sie prüfen sollen.

Das müssen Sie uns nicht einfach glauben. Sehen wir uns lieber ein Netz an.

*Quellen: IEC 61970-301, IEC 61970-552 und IEC 61970-600; ENTSO-E CIM-based Network Model Management Implementation Guide, Version 1.0.*

Weiter: [Das ist Svedala](./meet-svedala)
