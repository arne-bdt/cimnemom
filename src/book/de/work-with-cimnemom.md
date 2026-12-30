---
original: "02bcc82852e1"
---

# Arbeiten mit cimnemom

Dieses Buch spricht über Versionen, Zusammenführen, Kontexte und Ergebnisse, die zu alt sind. [cimnemom](https://github.com/arne-bdt/cimnemom) ist der Server dazu, und er macht diese Dinge jeden Tag. Diese Seite ist ein Rundgang durch seine Weboberfläche. Zum Lesen des Buches brauchen Sie ihn nicht.

Das Projekt ist jung und noch nicht für den produktiven Einsatz bereit. Machen Sie den Rundgang also mit Beispieldaten.

## Die Demo starten {#start-the-demo}

Nötig sind Docker mit Compose und eine Kopie des [Repositorys](https://github.com/arne-bdt/cimnemom). Dieser Befehl baut und startet alles. Beim ersten Mal braucht es Geduld.

```sh
docker compose -f compose.demo.yaml up --build --wait
```

Öffnen Sie `http://localhost:8080`. Die Demo enthält das Dataset `demo` mit Svedala und Belgovia, einige Regeln und drei Projekte. Außerdem hat sie vier Benutzer. Die [README](https://github.com/arne-bdt/cimnemom#try-the-demo) nennt sie samt Passwort.

| Benutzer | Rolle | Auf diesem Rundgang |
|---|---|---|
| `uma` | Model user (Benutzerin) | Liest |
| `mona` | Modeler (Modelliererin) | Ändert Daten in Branches und bittet um ein Review |
| `max` | Model manager (Modellverantwortlicher) | Gibt Änderungen für den Branch `main` frei |
| `ada` | Model administrator (Administratorin) | Verwaltet Schemas, Regeln, Datasets und Berechtigungen |

Beginnen Sie als `mona`. Um gleichzeitig `max` zu sein, öffnen Sie ein privates Fenster.

::: warning Die Demo und die Beispiele dieses Buches
Die Demo verlangt eine Anmeldung, und dieses Buch sendet nie ein Passwort oder ein Token. **Eigenen Endpunkt verwenden** funktioniert deshalb nicht mit der Demo. Um [das eigene Netz zu befragen](./own-data), starten Sie cimnemom ohne Anmeldung auf Ihrem Computer.
:::

## Sich zurechtfinden {#find-your-way}

Die Oberfläche von cimnemom ist englisch. Deshalb stehen die Namen von Menüs und Schaltflächen hier so, wie sie auf dem Bildschirm erscheinen.

Das Menü ordnet die Seiten nach der Art der Arbeit. Über jeder Seite wählt man das **Dataset** und die **Version**. „Current data (main)“ ist die Version, die sich alle Benutzer teilen. Die anderen Versionen tragen die Namen von Projekten und Änderungen, mit dem Namen des Branches in Klammern. Dieselbe Leiste nennt die Zeitzone aller Zeitangaben. Die Schaltfläche „Help“ erklärt die Seite und verweist auf ein Kapitel dieses Buches.

Wer sich verlaufen hat, geht zu „Start“. Dort steht, wie viele Umspannwerke, Leitungen und Lasten das Netz hat, dazu die eigene offene Arbeit, die Reviews, die auf Sie warten, die Probleme in den Daten und die letzten Änderungen.

## Eigene Daten importieren {#bring-in-your-data}

*Das Problem: Eine CIMXML-Datei sagt nicht, welche Werte Zahlen sind, und Modelle hängen voneinander ab.*

In der Demo ist dieser Schritt schon erledigt. Verwenden Sie für das eigene Netz eine Installation ohne Anmeldung, in der Sie alle Rechte haben. Die ersten beiden Schritte finden auf „Datasets and branches“ statt, die anderen auf „Import and export“:

1. **Ein Dataset.** Geben Sie einen Namen ein und wählen Sie „Make a dataset“. Das ist ein Behälter mit einer eigenen Historie.
2. **Schemas.** Wählen Sie „Add schemas“ und nehmen Sie die RDFS-Dateien Ihrer Profile von [ENTSO-E](https://github.com/entsoe/CGMES-AP). Sie sind das [Wörterbuch](./dictionary): Aus ihnen kennt der Server Typen und Einheiten.
3. **Gemeinsame Daten und Boundaries.** Das sind die Objekte, die sich [alle Netze teilen](./boundaries).
4. **Netze.** EQ, SSH und danach TP und SV, falls vorhanden. Ein ZIP-Archiv mit allen ist auch in Ordnung.

Für die Schritte 3 und 4 dient „Import models“. Achten Sie zuerst auf das Feld „Content“ (Inhalt). Der übliche Wert ist „as the header tells“, also das, was der Header sagt. Eine Boundary für CGMES 3.0 mit dem älteren Header `md:FullModel` kann wie ein Netz aussehen. Wählen Sie für eine solche Datei „boundary“. Für gemeinsame Daten mit diesem Header wählen Sie „common data“.

Jede Datei und jedes Archiv wird zu einem **Commit**: einer Version mit Autor, Zeit und Nachricht. Überschrieben wird nichts. Die Seite „History“ listet alle Commits auf, und „Models“ zeigt, welches Modell es für welche Zeit gibt.

**Wann können Sie Ihre Dateien löschen?** Die Seite zeigt den Zustand jeder Datei. Zuerst liest der Server die Datei. Dann ist sie *readable* (lesbar): Sie und Ihre Kollegen können schon mit den Daten arbeiten, während der Server sie noch auf seine Festplatte schreibt. Erst *saved* (gespeichert) bedeutet, dass die Daten auch einen Stromausfall überstehen. Heben Sie Ihre Dateien also bis dahin auf. Die Seite dürfen Sie inzwischen verlassen, aber erst, wenn der Server alle Dateien hat.

Manchmal schlägt das Speichern fehl, zum Beispiel wenn der Server im falschen Moment ausfällt. Die Daten verschwinden dann wieder, und die Datei ist *not saved* (nicht gespeichert). Die Seite nennt den Grund, und Ihre Startseite erinnert Sie eine Woche lang daran. Senden Sie dieselben Dateien noch einmal, und die Erinnerung ist weg. Enthält Ihr ZIP-Archiv fehlerhafte Dateien? Dann wird nichts importiert, und eine Tabelle nennt jede davon mit ihrem Problem.

Was, wenn zwei Kollegen je eine [Differenz](./differences) senden und beide von derselben Version ausgegangen sind? Bei der üblichen Regel „Die letzte Datei gewinnt“ verschwindet die Arbeit des ersten ohne Meldung. Hier stoppt der Server die zweite Datei. Wählen Sie „Combine the changes“, und Sie sehen, was die Datei enthält. „Save“ führt beide zusammen. Nur wenn beide denselben Wert geändert haben, müssen Sie entscheiden.

**Ein Import hat Vorrang.** Sie haben eine Leitung in `main` korrigiert, und dann kommt die nächste Lieferung ohne Ihre Korrektur? Es gelten die neuen Daten, und Ihre Korrektur steht nur noch in der Historie. Der Server warnt Sie nicht. Machen Sie eigene Änderungen also nicht dort, wo die Lieferungen ankommen. Arbeiten Sie in dieser Reihenfolge:

1. Machen Sie Ihre Änderungen in einem eigenen Branch. Am besten eignet sich ein [Projekt](#plan-the-grid-of-the-future).
2. Importieren Sie neue Daten in den übergeordneten Branch, meistens `main`.
3. Wählen Sie im Projekt „Use the newest data of the parent“. Das setzt Ihre Änderungen auf die neuen Daten. Haben beide Seiten denselben Wert geändert, entscheiden Sie.
4. Führen Sie das Projekt mit dem übergeordneten Branch zusammen. Jetzt enthalten die neuesten Daten Ihre Änderungen.

Warum ein Projekt und nicht einfach ein Branch? Ein Modell hat einen Szenariozeitpunkt. Ohne Projekt bleibt eine Änderung bei dem Zeitpunkt der Daten, die Sie geändert haben. Angenommen, Sie korrigieren in Ihrem Branch das EQ von Montag, und `main` bekommt ein EQ für Dienstag. Nach dem Zusammenführen steht Ihre Korrektur im EQ von Montag, aber nicht in dem von Dienstag. Nur die Aktualisierung eines Projekts nimmt sie mit. Es gibt einen [Plan für Stammdaten ohne Zeitpunkte](https://github.com/arne-bdt/cimnemom/blob/main/docs/studies/master-data-and-scenarios.md), und damit wird dieser Unterschied verschwinden.

Noch keine Daten für morgen? Am Ende der Seite „Models“ können Sie die Eingaben eines Zeitpunkts auf einen neuen Szenariozeitpunkt kopieren. Die Lasten von heute sind ein guter Anfang für morgen.

## Daten finden und verstehen {#find-and-understand-data}

*Das Problem: Ein Leistungsschalter steht in mehreren Dateien, und keine davon erzählt die ganze Geschichte.*

Drei Wege führen zu einem Objekt:

- **Suchen** nach einem Namen, einem Typ oder einem Identifikator. Schon beim Tippen erscheinen die ersten Vorschläge: „line“ liefert alle Leitungsabschnitte. Ein Stern ersetzt beliebigen Text, zum Beispiel `T1*`. Die Taste `/` öffnet die Suche auf jeder Seite.
- **„Data“** beginnt mit den üblichen Betriebsmitteln und ihrer Anzahl und listet dann alle Typen auf. Ein allgemeiner Typ enthält seine besonderen: „Energy consumer“ umfasst auch die Lasten vom Typ „Conform load“. Wählen Sie einen Typ, um seine Objekte zu sehen. „Show as a table“ zeigt die Spalten, die Sie haben möchten.
- **„Grid structure“**, eine Ansicht von „Data“, führt von einer Region zu ihren Umspannwerken und Spannungsebenen.

Die Kollegen mit dem Kartensystem sagen nicht „T1“. Sie sagen „4711“. Unter „Import and export“ können Sie für jedes System eine Liste solcher Namen laden. Die Suche findet den Transformator dann auch als 4711, und seine Seite zeigt beide Namen. Die Liste verrät noch mehr: Ein Name ohne Objekt ist eine Lücke zwischen den beiden Systemen.

Die Seite eines Objekts setzt die [Profile](./profiles) wieder zusammen. Die erste Tabelle, meistens „Core Equipment“, stammt aus dem Profil, das das Objekt erzeugt, und die anderen ergänzen weitere Werte. Neben jedem Wert steht ein Schlüsselwort wie EQ oder SSH. Namen mit gepunkteter Linie haben eine Beschreibung aus dem Schema. Am Ende sehen Sie, welche Objekte auf dieses hier verweisen.

„Diagrams and map“ zeigt dieselben Objekte als Bild, wenn die Daten [DL oder GL](./exchange#a-drawing-and-a-map) enthalten. Mit „Make a diagram“ entsteht ein neues aus den Verbindungen in den Daten.

## Ändern und speichern {#change-and-save}

*Das Problem: Eine halb fertige Änderung darf die anderen nicht stören.*

Öffnen Sie als `mona` eine Leitung und wählen Sie „Edit“. Sie arbeiten jetzt in einer privaten Kopie. Ändern Sie den Widerstand und wählen Sie „Add to your changes“. Der alte Wert bleibt neben dem neuen sichtbar. Weicht der neue stark ab, bekommt er eine Markierung. Ein Komma an der falschen Stelle ist ein Fehler, den jeder einmal macht. Ändern Sie so viele Objekte, wie Sie brauchen. Für viele gleiche Änderungen geht es mit „Edit the table“ schneller. Für Hunderte von Objekten [nehmen Sie eine Tabellenkalkulation](#work-with-a-spreadsheet).

Gibt es etwas noch nicht? Beim Bearbeiten hat die Seite eines Umspannwerks die Liste „Add a part“. Wählen Sie, was Sie brauchen, zum Beispiel eine Spannungsebene. Das neue Objekt ist dann schon mit seinem Umspannwerk verbunden.

Die Kopfzeile zeigt jetzt auf jeder Seite „Your changes“ und deren Anzahl. Mit einer Anmeldung finden Sie sie auch in einem anderen Browser. Wenn Sie fertig sind, wählen Sie diesen Link. Die Seite „Your changes“ zeigt jedes geänderte Objekt. Sie können jedes davon rückgängig machen oder mit „Discard …“ alle verwerfen. Sind Sie zufrieden, schreiben Sie eine Nachricht und wählen „Save“. Alle Änderungen zusammen werden ein Commit.

Nur ein Model manager darf `main` ändern. Die Änderungen von `mona` kommen deshalb in einen neuen Branch, und die Seite schlägt einen Namen dafür vor. Ein [Branch](./parallel-plans#do-it-every-day) ist eine Reihe von Versionen mit einem Namen, neben `main`.

Was, wenn jemand denselben Wert geändert hat, bevor Sie gespeichert haben? Der Server speichert nichts und zeigt beide Seiten. Sie wählen den richtigen Wert. Das ist der [Drei-Wege-Merge](./parallel-plans#put-the-changes-together), mit einem Menschen für den schwierigen Teil.

Ist Ihnen in einem Schritt ein Fehler passiert? Die Seite „History“ zeigt jeden Schritt, bevor Sie speichern, und die neuesten Schritte können Sie dort vollständig rückgängig machen. Ein gespeicherter Commit bleibt in der Historie, denn vielleicht arbeiten andere Benutzer damit. Wählen Sie daneben „Undo“: Die Seite zeigt zuerst, was das Rückgängigmachen ändert, und erstellt dann einen neuen Commit mit den umgekehrten Änderungen. Hat ein späterer Commit denselben Wert geändert, entscheiden Sie, welcher Wert richtig ist.

## Mit einer Tabellenkalkulation arbeiten {#work-with-a-spreadsheet}

*Das Problem: Zweihundert neue Lasten stehen in einer Liste, und niemand möchte zweihundert Formulare ausfüllen.*

Öffnen Sie unter „Data“ einen Typ und wählen Sie „Show as a table“. Die Gruppe „CSV file“ verbindet diese Tabelle mit Ihrer Tabellenkalkulation:

1. Wählen Sie „Export as CSV“. Gibt es noch keine Objekte dieses Typs? Dann nehmen Sie „Empty CSV file“: Diese leere Datei hat alle Spalten, die das Schema kennt.
2. Ändern Sie die Datei in Ihrer Tabellenkalkulation.
3. Wählen Sie „Edit the table“ und danach „Import a CSV file“.

Was Sie in die Datei schreiben, entscheidet, was passiert:

| Sie möchten | Schreiben Sie |
|---|---|
| Einen Wert ändern | Den neuen Wert in seine Zelle |
| Einen Wert löschen | Nichts: die Zelle leeren |
| Ein Objekt hinzufügen | Eine neue Zeile mit leerem `Identifier` |
| Ein Objekt löschen | `delete` in die Spalte `Action` |

Eine Zeile, die Sie aus der Datei entfernen, löscht nichts. Sie können also nur die zehn Zeilen behalten, die Sie interessieren.

Eine neue Last muss zu einer Spannungsebene gehören. Statt ihres Identifikators können Sie den Namen der Ebene schreiben, wenn nur eine Ebene diesen Namen hat. Die Spalten, die mit „Name of“ beginnen, sind nur eine Lesehilfe. Der Import ignoriert sie.

Schreibt Ihre Tabellenkalkulation `0,5` und nicht `0.5`? Wählen Sie vor dem Export und vor dem Import „Decimal comma“ (Dezimalkomma). Die Seite lehnt dann eine Zahl wie `1.500` ab. Ist das eineinhalb oder eintausendfünfhundert? Raten wäre in der Hälfte der Fälle falsch.

Bevor sich etwas ändert, erscheint eine Vorschau: wie viele Objekte neu, geändert, gelöscht oder gleich sind, und jede Änderung in einer Tabelle. Ist eine Zelle falsch, wird nichts importiert, und die Seite nennt Zeile und Spalte. „Add to your changes“ übernimmt alles als einen Schritt in Ihre private Kopie.

Vorsicht bei einer Datei mit neuen Zeilen. Importieren Sie sie ein zweites Mal, haben Sie dieselben Lasten doppelt. Die Seite warnt Sie. Um die neuen Lasten später zu ändern, exportieren Sie die Tabelle noch einmal: Jetzt haben sie Identifikatoren.

## Validieren {#validate}

*Das Problem: Ein Wert kann den richtigen Typ haben und trotzdem Unsinn sein.*

Gehen Sie zu „Validation“, wählen Sie einen Regelsatz und dann „Validate the data“. Ein **Regelsatz** (rule set) ist eine Gruppe von [SHACL-Shapes](./validate-the-breakers) für eine Aufgabe. Der Bericht fasst die Befunde in Gruppen zusammen, und jeder führt zu seinem Objekt.

Die Demo enthält einige Beispielregeln. Eine davon sagt, dass ein Grenzwert für kurze Zeit nicht niedriger sein darf als der dauerhafte. Dieses Problem kennen Sie aus [Zahlen, die lügen](./numbers#is-the-line-overloaded).

Auf der Seite „Rules“ fügt ein Model administrator die Shapes von ENTSO-E oder andere hinzu. Dort legt man auch fest, wann ein Regelsatz läuft. Er kann im Hintergrund laufen, oder er kann eine Aktion anhalten, wenn er einen Fehler findet.

Ein Bericht ohne Befunde bedeutet nicht, dass das Netz richtig ist. Er bedeutet, dass [diese Regeln](./validity) nichts gefunden haben.

## Quality Gates {#quality-gates}

*Das Problem: „Ist das Netz gut genug?“ Gut genug wofür?*

Ein Netz ohne Daten für Kurzschlüsse ist für eine Schutzstudie nutzlos und für eine Lastflussberechnung trotzdem perfekt. Eine einzige Antwort für alle Zwecke genügt also nicht. Ein **Quality Gate** (Qualitätstor) beantwortet die Frage für einen Zweck. Es ist ein Regelsatz mit einer Kennzeichnung, zum Beispiel „Ready for power flow“ (bereit für die Lastflussberechnung).

Die Seiten „Start“, „Validation“, „Your changes“, „Review“ und die Seite eines Commits zeigen jedes Gate mit einer dieser Antworten:

| Status | Was er sagt |
|---|---|
| ✔ Passed (bestanden) | Die Regeln dieses Gates haben nichts gefunden, was Sie aufhält. Die Seite sagt auch, wie viele Sätze von Shapes ausgewertet wurden und wie viele Regeln ausgeschaltet sind. |
| ✖ Not passed (nicht bestanden) | Eine Regel hat ein Problem gefunden, eine Regel hat einen Fehler gemeldet, oder nötige Daten fehlen. Dazu gehört auch eine Boundary, auf die Ihr EQ verweist und die niemand importiert hat. |
| ▲ Out of date (veraltet) | Es gibt einen Bericht, aber danach haben sich die Daten oder die Regeln geändert. |
| ○ Not examined (nicht geprüft) | Niemand hat diese Daten validiert, oder es gibt keine Regeln dafür. |
| … Running (läuft) | Einen Moment Geduld. |
| – You cannot read all data of this gate (nicht alle Daten sind für Sie lesbar) | Ein Teil der Daten ist für Sie verborgen. Deshalb kann Ihnen niemand versprechen, dass alles gut ist. |

„Validate“ prüft alle Gates, für die es keine aktuelle Antwort gibt. Enthält Ihr Dataset mehr als ein Netz? Dann hat jedes Netz seine eigene Zeile. Enthält es viele Zeitpunkte? Öffnen Sie auf der Seite „Validation“ den Bereich „All authorities and times“, um jeden davon zu sehen.

### Ein Gate anlegen {#make-a-gate}

Dafür brauchen Sie das Recht „Rules“. Ein Model administrator hat es immer und kann es Ihrer Rolle auf der Seite „Permissions“ geben. Gehen Sie zu „Rules“. Unter den Regelsätzen stehen zwei Entwürfe: einer für die Lastflussberechnung und einer für den Kurzschluss. Ein Entwurf wählt die Shapes in Ihrem Dataset nach ihren Profilen aus. Er weiß nichts über Ihre Arbeit, und er bewirkt nichts, solange Sie ihn nicht speichern. Sehen Sie ihn sich an wie den Vorschlag eines neuen Kollegen.

Am Anfang wartet ein Gate aus einem Entwurf auf Sie: Es hat erst dann eine neue Antwort, wenn jemand „Validate“ wählt. Möchten Sie die Antwort nach jeder Änderung sehen? Öffnen Sie die Einstellungen des Gates und setzen Sie „Each commit on a branch“ auf „in the background“. Der Server macht die Arbeit dann, während Sie weitermachen.

Hat das Dataset keine Shapes für die nötigen Profile, sagt die Seite, welche fehlen. Die wenigen Regeln der Demo sind ein Beispiel dafür. Fügen Sie zuerst die Shapes von ENTSO-E hinzu.

### Wenn eine Regel zu streng ist {#when-a-rule-is-too-strict}

Veröffentlichte Regeln sind für alle da. Manchmal hält eine davon Sie aus einem Grund auf, der für Sie keine Rolle spielt. Ändern Sie nicht die Datei. Geben Sie der Regel in Ihrem Gate einen **eigenen Schweregrad** (own severity):

- Für eine einzelne Regel öffnen Sie einen Bericht. Neben jeder Gruppe von Befunden steht ein Feld mit dem Schweregrad. Wählen Sie einen anderen, schreiben Sie, warum, und speichern Sie.
- Für viele Regeln öffnen Sie den Regelsatz auf der Seite „Rules“. Filtern Sie die Liste, wählen Sie die Regeln aus und setzen Sie den Schweregrad für alle.

„Warning“ und „Info“ lassen die Befunde sichtbar, halten aber nichts auf, wenn das Gate nur auf Verletzungen achtet. „Off“ (aus) geht weiter: Der Server sieht gar nicht erst nach. Ein Problem bleibt dann unbekannt. Deshalb sagt das Gate immer, wie viele Regeln ausgeschaltet sind, und der Bericht nennt sie.

Sie müssen einen Grund angeben, und jeder Bericht zeigt ihn neben dem veröffentlichten Schweregrad, mit Ihrem Namen. In zwei Jahren wird jemand fragen, warum diese Regel nicht zählt. Dieser Jemand könnten Sie sein.

Brauchen Sie eine strengere und eine lockerere Variante? „Copy“ erstellt ein zweites Gate mit denselben Schweregraden.

## Eine zweite Person fragen {#ask-a-second-person}

*Das Problem: Niemand findet die eigenen Fehler.*

Nachdem `mona` in ihren neuen Branch gespeichert hat, sieht sie die Seite „Review“. Sie listet alle Änderungen des Branches auf. Der Titel steht schon da, er kommt aus ihrer Nachricht. Sie wählt „Ask for a review“. Damit entsteht ein **Änderungssatz** (change set): ein Vorschlag mit einem Status und einem Verlauf von Kommentaren.

Jetzt ist `max` an der Reihe. Der Änderungssatz wartet auf seiner Seite „Start“. Er liest die Änderungen und hat zwei Möglichkeiten:

- „Approve and merge“ bringt die Änderungen in den Branch `main`.
- „Reject“ schickt sie zurück. Dafür ist ein Kommentar mit dem Grund nötig.

Ändert `mona` ihren Branch in der Zwischenzeit, sagt die Seite das. Niemand gibt etwas frei, was er nicht gesehen hat.

## Das Netz der Zukunft planen {#plan-the-grid-of-the-future}

*Das Problem: Ein neues Umspannwerk ist in drei Jahren fertig. Seine Daten müssen jetzt schon existieren, aber nicht im Netz von heute.*

Ein **Projekt** ist ein Plan mit einem Zieldatum und einem eigenen Branch. Gehen Sie zu „Projects“ und sehen Sie sich die Zeitachse der Demo an. Die Tabelle vergleicht jedes Projekt mit den anderen Daten. Zwei ihrer Spalten:

- „Parent“: Hat jemand dieselben Daten in `main` geändert?
- „Other projects“: Ändern zwei Pläne dieselben Objekte? In der Demo geben zwei Projekte dem Umspannwerk Alfavik verschiedene Namen. Öffnen Sie eines davon: Die Seite sagt, wer sich einigen muss und wie Sie den Konflikt lösen können.

Für einen eigenen Plan wählen Sie „New project“. Er bekommt einen neuen Branch, oder Sie wählen einen Branch, der Ihre Änderungen schon enthält. „Open the data of the project“ führt zu seinem Branch, und dort bearbeiten Sie wie gewohnt. Bekommt `main` ein neueres Modell, verwenden Sie „Use the newest data of the parent“. Ein Model manager wählt „Agree to the project“ und führt es später zusammen, wenn der Plan Wirklichkeit wird.

Und wie sieht das Netz an einem bestimmten Tag aus? Geben Sie unter „Future grid“ ein Datum ein und wählen Sie „Calculate“. Der Server ergänzt `main` um alle vereinbarten Projekte bis zu diesem Datum. Auf Wunsch kommen auch Projekte hinzu, die erst geplant sind. Das Ergebnis ist ein Netz, das Sie öffnen und validieren können, aber in `main` ändert sich nichts. Die Seite nennt auch jedes Projekt, das nicht gepasst hat, mit dem Grund.

Nach einiger Zeit löscht der Server dieses Netz. Brauchen Sie es länger, verwenden Sie „Keep this grid“: Es bekommt einen eigenen Branch und einen eigenen Szenariozeitpunkt. Dann können Sie damit rechnen und es an jemanden senden, wie jedes andere Modell.

## Das Netz mit Zeitreihen verbinden {#connect-the-grid-with-time-series}

*Das Problem: Die Prognose nennt ihn `PLAN.NORTH.P`, das Netz nennt ihn G1, und nur ein Kollege weiß, dass beides zusammengehört.*

Fahrpläne, Prognosen und Messwerte liegen meistens in einer anderen Datenbank. Ihre Zeitreihen haben eigene Namen. Eine **Zuordnung** (mapping) hält fest, welche Zeitreihe zu welchem Wert im Netz gehört. In cimnemom sind das ganz normale Daten, mit dem Schlüsselwort `TSM`. Sie lassen sich also bearbeiten, prüfen und in der Historie verfolgen, wie eine Leitung oder eine Last.

Ein Model administrator bereitet das einmal vor. Auf der Seite „Datasets and branches“ steht unter „Profiles from cimnemom“ eine Zeile für `TSM`. Eine Schaltfläche fügt das Profil und seine Regeln hinzu. Danach enthält das Menü die Seite „Time series“.

Eine Zuordnung hat drei Arten von Objekten:

| Objekt | Was es sagt | Beispiel |
|---|---|---|
| Provider (Anbieter) | Welches System die Zeitreihe hat | `PLANS`, in der Gruppe `forecast` |
| Series (Zeitreihe) | Der genaue Name in diesem System | `PLAN.NORTH.P` |
| Target (Ziel) | Welche Eigenschaft welches Objekts den Wert bekommt | Die Wirkleistung von G1 |

Ein Ziel kann einen Teil einer Zeitreihe bekommen. Gilt ein Fahrplan für ein Kraftwerk mit zwei gleichen Maschinen, bekommt jede Maschine den Anteil 0,5. Der Faktor ändert die Einheit oder das Vorzeichen. Ein Fahrplan mit positiven Zahlen für die Erzeugung braucht den Faktor −1, denn in CIM ist [Erzeugung negativ](./numbers#the-sign-is-a-direction).

Die Seite „Time series“ stellt dann die nützlichen Fragen. Was ist falsch? Eine Zeitreihe mit den Anteilen 0,5 und 0,4 verliert ein Zehntel ihrer Leistung. Was fehlt? Für jeden Typ sehen Sie, wie viele Objekte eine Zeitreihe haben und wie viel Leistung keine hat. Wählen Sie eine Zeile, und die größte Lücke steht oben. „Connect“ öffnet ein neues Ziel dafür.

Es gibt noch einen zweiten Weg: Das Formular einer Last oder einer Maschine hat den Abschnitt „Values from series“. So kommen eine neue Maschine und ihr Fahrplan gemeinsam ins Netz, in einem Commit.

Ein Objekt ohne Zeitreihe ist nicht immer ein Fehler. Aber bei einer Maschine mit 500 MW, für die niemand einen Fahrplan hat, lohnt es sich nachzufragen.

::: info Noch nicht vollständig
cimnemom liest die Werte noch nicht aus der anderen Datenbank. Heute ist die Zuordnung eine Dokumentation, die ein Computer prüfen kann.
:::

## Etwas ohne Risiko ausprobieren {#try-something-without-a-risk}

*Das Problem: „Was wäre, wenn“-Fragen brauchen viele Änderungen, die niemand behalten möchte.*

Eine **Studie** ist eine getrennte Kopie der Daten für einen Zeitraum. Sie ist ein eigenes Dataset. Gehen Sie zu „Studies“, geben Sie einen Namen, einen Anfang und ein Ende ein und wählen Sie „Make the study“. Sie können sie auf einige Modellierungsstellen (authorities) beschränken und Profile weglassen.

Ändern Sie, was Sie möchten. Die Studie wirkt sich nicht auf ihre Quelle aus, und neue Daten in der Quelle wirken sich nicht auf die Studie aus. „Compare“ zeigt, was Sie seit dem Anfang geändert haben oder was in einer zweiten Studie anders ist. Auf der Seite „Compare“ steht das unter „Studies“.

Löschen Sie in einer Studie ein Objekt, verschwinden seine Werte auch zu allen anderen Zeitpunkten, zum Beispiel seine Leistung in jeder Stunde. Bevor Sie „Delete“ wählen, zeigt die Seite, wie viele Werte und Zeitpunkte das betrifft. Ein einziges „Undo“ bringt alles zurück. Die Ergebnisse von Berechnungen bleiben, auch die zum gewählten Zeitpunkt, aber der Server weiß, dass sie veraltet sind. Für neue rechnen Sie noch einmal.

Wann nimmt man also was?

| Sie möchten | Verwenden Sie |
|---|---|
| Das Netz von heute korrigieren oder ändern | Einen Branch und ein Review |
| Eine Änderung für ein späteres Datum vorbereiten | Ein Projekt |
| Andere Annahmen für einen Tag oder eine Woche ausprobieren | Eine Studie |

## Sehen, welche Versionen zusammengehören {#see-which-versions-belong-together}

*Das Problem: „Nimm die neueste Datei jedes Profils“ [ergibt ein falsches Bild](./model-header#the-result-that-is-too-old).*

Ein Dataset kann viele Netze, Stunden und Versionen enthalten. Der **Kontext** ist der Teil, der gerade für Sie gilt. Die Leiste über jeder Seite mit Daten zeigt die Modellierungsstellen und den Szenariozeitpunkt, und beides lässt sich dort ändern. Der Server macht dann Folgendes:

1. Er nimmt die neuesten Eingaben für diesen Zeitpunkt, zum Beispiel EQ und SSH.
2. Er folgt ihren Verweisen zu den anderen Modellen, die sie brauchen, zum Beispiel zur Boundary.
3. Er nimmt ein Ergebnis wie TP oder SV nur dann hinzu, wenn es aus genau diesen Eingaben entstanden ist.

Ändern Sie eine Last, verschwindet das alte SV aus dem Kontext. Das ist kein Fehler. Es enthält Spannungen für einen [Zustand, den niemand mehr annimmt](./power-flow#a-result-has-an-expiry-date). Die Seite warnt dann: „The data is not complete.“ (Die Daten sind nicht vollständig.) Der Link „Show the reasons“ öffnet die Seite „Context“. Sie zeigt die ausgewählten Modelle, die weggelassenen, die fehlenden und die Gründe.

Möchten Sie das alte Ergebnis mit seinen alten Eingaben sehen? Wählen Sie dort „Start from the newest SV“. Der Server beginnt dann beim Ergebnis und nimmt genau die Versionen, die es verwendet hat.

## Eine Lastflussberechnung ausführen {#calculate-a-power-flow}

*Das Problem: Die Daten haben sich geändert, und das Ergebnis passt nicht mehr.*

Gehen Sie zu „Calculations“. Wählen Sie ein Netz und einen Zeitpunkt und sehen Sie sich die Parameter an. Die üblichen Werte sind ein guter Anfang. Wählen Sie dann „Calculate the power flow“. Die Berechnung läuft in einem getrennten Programm, einem **Modul**. cimnemom bringt ein Modul für PowSyBl mit, eine Open-Source-Bibliothek für Netzberechnungen. Wer den Server betreibt, kann ein zweites Modul für [Sparlectra](https://github.com/Welthulk/Sparlectra.jl) hinzufügen. Dann können Sie dasselbe Netz mit beiden berechnen und die Ergebnisse vergleichen.

Ist die Berechnung [konvergiert](./power-flow#did-it-converge), steht dort: „The power flow has a solution.“ (Die Lastflussberechnung hat eine Lösung.) Die großen Zahlen darunter beantworten die nächste Frage: Ist das Netz sicher? Die Tabelle „Violated limits“ (verletzte Grenzwerte) nennt dann jede überlastete Leitung und jede Spannung außerhalb ihrer Grenzen.

Wählen Sie „Show“ in einer Zeile, und Sie sehen das Objekt in einem Schaltbild, mit Farben für die Auslastung. Ihre Daten enthalten kein Schaltbild dieses Umspannwerks? Dann zeichnet die Seite eines aus den Daten.

Zuerst sehen nur Sie das Ergebnis.

- „Open the result“ zeigt es mit allen gewohnten Seiten.
- „Adopt it into …“ übernimmt es in Ihre Änderungen, Ihren Branch oder einen neuen Branch.
- „Discard“ verwirft es.

Die Dauer, die Parameter und weitere Zahlen stehen unter „Details“.

Um den [Ausfall einzelner Elemente](./power-flow#what-if-a-line-fails) zu untersuchen, wählen Sie „Outages (N-1)“ als Berechnung. Das Ergebnis ist eine Liste mit den schwersten Ausfällen zuerst. Die Berechnung ändert keine Daten. Während das Modul arbeitet, zeigt ein Balken, wie viele Ausfälle schon berechnet sind.

Gibt es keine Lösung, nennt die Seite den Grund. Enthalten die Daten viele Szenariozeitpunkte, kann eine Berechnung einige oder alle davon umfassen. Ein Fehlschlag hält die anderen Zeitpunkte nicht auf.

Nach einer Lastflussberechnung für viele Zeitpunkte lautet eine zweite Frage: Wie lange? Eine Linie zeigt die höchste Auslastung zu jedem Zeitpunkt. Darunter hat jedes Objekt mit einem verletzten Grenzwert Balken vom Anfang bis zum Ende des Problems, mit dem schlimmsten Wert. Die Tabelle der Zeitpunkte beginnt mit dem schlimmsten und nicht mit Mitternacht. Klicken Sie auf die Linie oder bewegen Sie sich mit den Pfeiltasten, und öffnen Sie das Netz zu diesem Zeitpunkt.

Eine Warnung: Hat ein Zeitpunkt mehr als 50 Probleme, stehen nur die größten in der Liste. Die Seite sagt dann, dass die Balken nicht vollständig sind.

Und was ist *nahe* an seinem Grenzwert? Ein Objekt ohne Balken kann trotzdem bei 99 % liegen. Unter den Balken listet „Highest loadings“ die Betriebsmittel von oben her auf, auch unter 100 %. „Voltages“ und die Verluste stehen ebenfalls dort. Dafür ist keine eigene Berechnung nötig: Die Seite „Loadings and voltages“ liest dieselben Werte aus den Daten, auch wenn die Ergebnisse mit einer Datei von jemand anderem kamen. Kein Ergebnis für einen Zeitpunkt oder nur ein altes? Die Seite sagt, welche Zeitpunkte das sind. „Kein verletzter Grenzwert“ und „kein Ergebnis“ sind zwei sehr verschiedene Dinge. Aus demselben Grund zählt die Seite die Objekte, die sie nicht vergleichen konnte, zum Beispiel eine Leitung ohne Fluss in der Datei.

Ein ganzer Tag braucht einige Zeit, und Sie müssen nicht auf dieser Seite warten. Der Reiter „Your calculations“ listet alles auf, was Sie gestartet haben, in allen Datasets: was wartet, was läuft, was fehlgeschlagen ist und warum. Dort können Sie eine Berechnung auch anhalten, zum Beispiel weil Sie den falschen Tag gewählt haben.

### Würde ein zweiter Transformator helfen? {#would-a-second-transformer-help}

In der Demo nennt die Tabelle den Transformator CT31_T401 von Svedala mit mehr als 100 % seines Grenzwerts. Öffnen Sie ihn, wählen Sie „Make a copy“ und geben Sie einen Namen ein. Die Seite zählt auf, was dazugehört: zwei Terminals, zwei Transformatorseiten, zwei Sätze von Grenzwerten. Alle bekommen neue Identifikatoren, und die Kopie hat dieselben Verbindungen. Genau das heißt „parallel“ in den Daten. Rechnen Sie noch einmal: Die Überlastung ist weg.

Das alles geschieht in Ihrer eigenen Kopie der Daten. Ist die Idee gut, speichern Sie sie in einen neuen Branch. Erstellen Sie dann ein [Projekt](#plan-the-grid-of-the-future) mit diesem Branch. Ist sie es nicht, verwerfen Sie sie.

### Wo ist Platz für einen Solarpark? {#where-is-space-for-a-solar-park}

Jemand möchte 20 MW anschließen. Wo kann das Netz sie aufnehmen? Wählen Sie „Capacity for connections“ (Kapazität für Anschlüsse) als Berechnung und „GENERATION“ (Erzeugung) als neuen Anschluss. Das Modul probiert jede Spannungsebene durch: Es erhöht die Leistung, bis die erste Leitung, der erste Transformator oder die erste Spannung die Grenzen verlässt. Die Tabelle zeigt die freie Kapazität in Megawatt und was Sie aufhält.

Meistens ist das eine Leitung, ein Transformator oder eine Spannung. „Also without the connection“ heißt, dass der Grenzwert schon heute verletzt ist und Ihr Park es schlimmer macht. Es kann auch andere Gründe geben:

- **Die Generatoren haben keine Reserve mehr.** Jemand muss die Leistung für eine neue Last liefern. Sind alle Generatoren an ihrem Maximum, ist nicht der Ort selbst das Problem.
- **Keine Lösung mit mehr Leistung.** Die Berechnung findet keinen Netzzustand mit mehr Leistung. Achten Sie auf die Spannungen in der Nähe dieses Ortes.
- **Die größte untersuchte Leistung.** Die Suche endete bei dem Wert, den Sie eingegeben haben. Der Ort kann diese Leistung aufnehmen, und möglicherweise mehr.

Ein Netz ohne Grenzwerte in seinen Daten liefert immer die größte untersuchte Leistung. Das ist keine gute Nachricht, das sind fehlende Daten. Die Zahlen sind auch nicht auf das letzte Megawatt genau: Die Suche endet, wenn sie auf 2 % genau ist.

Lesen Sie die Zahlen mit Vorsicht. Jede davon setzt voraus, dass sonst niemand etwas anschließt. Zwei Parks, die jeder für sich passen, passen möglicherweise nicht zusammen. Und alle Netzelemente sind in Betrieb: Bei einer [ausgefallenen Leitung](./power-flow#what-if-a-line-fails) ist weniger Platz.

### Was hat sich seit der letzten Stunde geändert? {#what-changed-since-the-last-hour}

Die Berechnung von gestern hatte eine Lösung, die von heute hat keine. Gehen Sie zu „Compare“ und wählen Sie unter „Versions and times“ die beiden Zeitpunkte. Die erste Tabelle nennt jede Eigenschaft, die anders ist: zum Beispiel die Wirkleistung von 73 Lasten, mit einer Summe von +2.084 MW. Wählen Sie die Zeile, und die größten Änderungen stehen oben. Meistens endet die Suche hier.

Dieselbe Seite vergleicht zwei Versionen oder die Ergebnisse von zwei Berechnungen. Ändern Sie einen Parameter, rechnen Sie noch einmal und wählen Sie „Compare the result“.

### Woher die Zahlen kommen {#where-the-numbers-come-from}

In der Historie stehen das Modul, seine Version, die geänderten Parameter und die Version der Eingaben. So können Sie auch nächstes Jahr noch sagen, woher die Zahlen kommen.

## Routine einem Workflow überlassen {#let-a-workflow-do-the-routine}

*Das Problem: kopieren, validieren, rechnen. Jeden Morgen dieselben drei Schritte, und einer davon wird immer vergessen.*

Ein **Workflow** ist eine Liste von Schritten, die der Server für Sie ausführt. Sie starten ihn und schließen den Browser. Der Server macht weiter, auch nach einem Neustart. Workflows stehen auf der Seite „Workflows“.

Es gibt zwei Arten, weil die beiden Arten von Daten verschieden sind:

| Daten | Was ihre Workflows können |
|---|---|
| Stammdaten: das Netz ohne einen eigenen Tag | Sie validieren, auf `main` oder auf dem Branch eines Projekts |
| Eine Studie: eine Kopie für einen Zeitraum | Die Kopie erstellen, sie validieren und Lastflüsse, Ausfälle oder freie Kapazität berechnen |

Sie sehen nur die Workflows, die zu Ihrem Dataset passen. So kann niemand aus Versehen eine Lastflussberechnung mit Stammdaten starten. Darin gibt es keine Last, die zu einem Zeitpunkt gehört.

Ein neues Dataset hat keine Workflows. Lassen Sie in der Demo `ada` die Seite öffnen und „Example for master data“ und „Example for studies“ wählen. Ihr Browser speichert zwei kleine JSON-Dateien. „Add definitions“ bringt sie zurück in das Dataset. Vorher können Sie sie ändern, wenn Sie möchten. Stimmt etwas nicht, wird nichts gespeichert, und eine Tabelle nennt jedes Problem zusammen mit seinem Schritt.

Seien Sie jetzt `mona` und legen Sie eine Studie an. Das Formular hat ein neues Feld „After the copy“ (nach dem Kopieren), und der Workflow ist schon ausgewählt. Wählen Sie die Modellierungsstelle für das Ergebnis und dann „Make the study“. Sie landen auf der Seite des **Laufs** (run): einer einzelnen Ausführung des Workflows. Jeder Schritt sagt, was er macht, wie lange er braucht und was er gefunden hat, mit einem Link zu seinem Commit, seinen Berichten oder seiner Berechnung. Bis der Lauf fertig ist, erinnert jede Seite der Studie daran, dass sich die Daten noch ändern können.

### Wenn ein Lauf fehlschlägt {#when-a-run-fails}

Ein Lauf hält beim ersten Schritt an, der fehlschlägt, und nennt den Grund. Meistens liegt es an den Daten. Eine Lastflussberechnung ist nicht viel wert, wenn eine Leitung einen negativen Widerstand hat.

Korrigieren Sie die Daten und wählen Sie „Continue“. Die fertigen Schritte bleiben fertig, und die anderen verwenden Ihre korrigierten Daten. Möchten Sie einen Schritt wiederholen, der erfolgreich war? „Do again“ startet ihn, zusammen mit allem, was danach kommt. Bevor etwas startet, sehen Sie die Liste dieser Schritte.

„Continue“ behält, was Sie am Anfang eingegeben haben. Haben Sie die falsche Modellierungsstelle gewählt, nehmen Sie stattdessen „Start a new run with different inputs“. Das Formular enthält noch Ihre alten Werte, und die Studie bleibt dieselbe.

„All runs“ zeigt die Läufe aller Datasets, die Sie sehen können. Ihre eigenen Läufe können Sie dort abbrechen. Die Daten der fertigen Schritte bleiben.

## An jemanden senden {#send-it-to-somebody}

*Das Problem: Der Empfänger muss genau wissen, was Sie gesendet haben.*

Gehen Sie zu „Import and export“ und dort zu „Export“. Wählen Sie die Modellierungsstellen und den Zeitpunkt und dann „Export models“. Sie bekommen ein Archiv mit CIMXML-Dateien für alle Modelle des Kontexts. Enthalten die Daten viele Szenariozeitpunkte, können Sie einen ganzen Tag wählen: Ein Archiv enthält dann alle Stunden.

Manche Daten sind nur für die eigenen Kollegen bestimmt, zum Beispiel die Namen interner Systeme. Wer den Server betreibt, kann solche Profile als intern kennzeichnen. Ein Export lässt sie dann weg, und die Seite nennt sie. Darf der Empfänger diese Daten haben? Dann wählen Sie sie für diese Datei aus. Der nächste Export lässt sie wieder weg.

Für alle Stunden einer Studie gehen Sie zu „Studies“ und wählen „Export …“. Sie entscheiden über Größe und Sicherheit. Vollständige Modelle ergeben die größte Datei, aber jede Stunde funktioniert ohne die anderen. Ist jede Stunde die Differenz zur Stunde davor, ist die Datei meistens am kleinsten, aber eine verlorene Stunde macht alle Stunden danach unbrauchbar. Differenzen zur ersten Stunde liegen dazwischen: Nur die erste Stunde jeder Modellierungsstelle darf nicht verloren gehen.

Erst ein Export gibt einem geänderten Modell einen neuen Identifikator und eine neue Versionsnummer. Ihre zwanzig kleinen Commits davor gehen niemanden etwas an. Hat sich nichts geändert, bekommen Sie dieselben Modelle noch einmal, mit denselben Identifikatoren.

Mit „Only the differences from an earlier version“ bekommen Sie [Differenzmodelle](./differences). Senden Sie Daten an mehr als eine Stelle? Geben Sie bei jedem Export den Namen des Empfängers ein. Der Server merkt sich dann, wer was hat, und eine Datei enthält genau das, was diesem Empfänger fehlt. Ist unterwegs eine Datei verloren gegangen? Dann wählen Sie den letzten Export, der angekommen ist. Eine einzige Datei bringt den Empfänger auf die neueste Version, und alles, was Sie später senden, passt wieder. Wenn Sie lieber eine andere RDF-Datenbank verwenden, wählen Sie JSON-LD oder Jelly als Format.

## Die Demo stoppen {#stop-the-demo}

```sh
docker compose -f compose.demo.yaml down
```

Ihre Änderungen bleiben für den nächsten Start erhalten. Mit der Option `--volumes` löscht der Befehl auch sie.

*Quelle: die [Dokumentation von cimnemom](https://github.com/arne-bdt/cimnemom/tree/main/docs). Die Ideen von Versionen, Änderungssätzen und Projekten stehen auch im ENTSO-E CIM-based Network Model Management Implementation Guide, Version 1.0.*
