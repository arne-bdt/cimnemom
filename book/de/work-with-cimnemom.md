---
original: "1d90ff55a065"
---

# Arbeiten mit cimnemom

**cimnemom wird gerade neu gebaut; diese Seite beschreibt noch die erste Version.**

Versionen, Zusammenführen, Kontexte, veraltete Ergebnisse: Was Sie aus diesem Buch kennen, ist für [cimnemom](https://github.com/arne-bdt/cimnemom) Alltag. cimnemom ist der Server zum Buch, und diese Seite führt Sie durch seine Weboberfläche. Um das Buch zu lesen, brauchen Sie den Server nicht.

Das Projekt ist jung und noch nicht für den produktiven Einsatz bereit. Machen Sie den Rundgang also mit Beispieldaten.

## Die Demo starten {#start-the-demo}

Sie brauchen Docker mit Compose und eine Kopie des [Repositorys](https://github.com/arne-bdt/cimnemom). Dieser Befehl baut und startet alles. Beim ersten Mal ist etwas Geduld gefragt.

```sh
docker compose -f backup/compose.demo.yaml up --build --wait
```

Öffnen Sie `http://localhost:8080`. Die Demo hat zwei Datasets, und Sie werden beide brauchen:

| Dataset | Was darin steckt |
|---|---|
| `demo` | **Stammdaten** (master data): wie die Netze von Svedala und Belgovia aufgebaut sind, dazu drei Projekte, die daran etwas ändern. Keine Lasten, keine Zeitpunkte. |
| `demo-study` | Eine **Studie** zu diesen Netzen: die Lasten, die Erzeugung und die Spannungen in einer Sommernacht. Hier wird gerechnet. |

Außerdem gibt es einige Regeln und vier Benutzer, deren Passwort in der [README](https://github.com/arne-bdt/cimnemom/blob/main/backup/docs/first-system.md#try-the-demo) steht.

| Benutzer | Rolle | Auf diesem Rundgang |
|---|---|---|
| `uma` | Model user (Benutzerin) | Liest |
| `mona` | Modeler (Modelliererin) | Ändert Daten in Branches und bittet um ein Review |
| `max` | Model manager (Modellverwalter) | Gibt Änderungen für den Branch `main` frei |
| `ada` | Model administrator (Administratorin) | Verwaltet Schemas, Regeln, Datasets und Berechtigungen |

Beginnen Sie als `mona`. Um gleichzeitig `max` zu sein, öffnen Sie ein privates Fenster.

::: warning Die Demo und die Beispiele dieses Buches
Die Demo verlangt eine Anmeldung, und dieses Buch sendet nie ein Passwort oder ein Token. **Eigenen Endpunkt verwenden** funktioniert deshalb nicht mit der Demo. Um [Ihr eigenes Netz zu befragen](./own-data), starten Sie cimnemom ohne Anmeldung auf Ihrem Computer.
:::

## Sich zurechtfinden {#find-your-way}

Die Oberfläche von cimnemom ist englisch. Deshalb stehen die Namen von Menüs und Schaltflächen hier so, wie sie auf dem Bildschirm erscheinen.

Das Menü ordnet die Seiten nach der Art der Arbeit. In der Leiste oben auf jeder Seite wählen Sie das **Dataset** und die **Version**. „Current data (main)“ ist die Version, die sich alle Benutzer teilen. Die anderen Versionen heißen wie die Projekte und Änderungen, zu denen sie gehören, und in Klammern steht der Name des Branches. Die Schaltfläche „?“ erklärt die Seite und verweist auf ein Kapitel dieses Buches.

Was die Leiste sonst noch zeigt, hängt von der Art des Datasets ab:

- **Bei Stammdaten** steht dort „Today“ (heute). Ein Umspannwerk ändert sich nicht von Stunde zu Stunde, also gibt es auch keine Uhrzeit zu wählen. Ein späteres Datum aber schon: Dann sehen Sie [das Netz der Zukunft](#plan-the-grid-of-the-future).
- **Bei einer Studie** stehen dort der Zeitpunkt mit seiner Zeitzone und die Stammdaten, aus denen sie entstanden ist. Ihre übliche Version heißt „Study data (main)“.

Wenn Sie sich verlaufen haben, gehen Sie zu „Start“. Dort steht, wie viele Umspannwerke, Leitungen und Lasten das Netz hat, was bei Ihnen noch offen ist, welche Reviews auf Sie warten, welche Probleme es in den Daten gibt und was sich zuletzt geändert hat.

## Eigene Daten importieren {#bring-in-your-data}

*Das Problem: Eine CIMXML-Datei sagt nicht, welche Werte Zahlen sind, und Modelle hängen voneinander ab.*

In der Demo ist dieser Schritt schon erledigt. Verwenden Sie für Ihr eigenes Netz eine Installation ohne Anmeldung, denn dort haben Sie alle Rechte. Die ersten drei Schritte erledigen Sie auf der Seite „Datasets“ (im Menü unter „Manage“), die anderen auf „Import and export“:

1. **Ein Dataset.** Geben Sie einen Namen ein, wählen Sie als Typ „Master data“ (Stammdaten) und klicken Sie auf „New dataset“. Ein Dataset ist ein Behälter mit einer eigenen Historie.
2. **Schemas.** Klicken Sie auf „Add schemas“ und nehmen Sie die RDFS-Dateien Ihrer Profile von [ENTSO-E](https://github.com/entsoe/CGMES-AP). Sie sind das [Wörterbuch](./dictionary): Aus ihnen erfährt der Server die Typen und Einheiten.
3. **Profile.** Was in die Stammdaten gehört, legen Sie fest und nicht der Server. Die Tabelle „Profiles“ stellt zu jedem Profil zwei Fragen: Steht es in den Stammdaten? Und wofür gilt eine Datei in einer Studie: für die ganze Studie, für einen Tag, eine Stunde, 15 Minuten oder nur genau für ihren Zeitpunkt? Üblich ist: EQ steht in den Stammdaten und gilt für die ganze Studie, SSH gibt es nur in Studien.
4. **Gemeinsame Daten und Boundaries.** Das sind die Objekte, die sich [alle Netze teilen](./boundaries).
5. **Netze.** EQ und alle anderen Dateien, die in die Stammdaten gehören.
6. **Eine Studie.** SSH, TP und SV sagen, wie das Netz zu einem bestimmten Zeitpunkt betrieben wird. Sie gehören deshalb in eine Studie.

Bei Ihnen steckt alles in einem einzigen ZIP-Archiv? Nehmen Sie es, wie es ist. Die Seite erkennt, welche Dateien nicht in die Stammdaten gehören, importiert erst einmal nichts und fragt nach. Klicken Sie auf „Import only the files for the master data“ (nur die Dateien für die Stammdaten importieren). Den Rest holen Sie anschließend mit „Import this file into a study“ in eine Studie. Das Formular dafür öffnet sich, und Ihr Archiv und die richtigen Tage sind schon eingetragen. Haben Sie ein Profil in der Tabelle vergessen? Dann holt die Seite die Frage hier nach, und danach läuft der Import weiter.

Und wenn eine Datei erst für nächstes Jahr gedacht ist? Dann fragt die Seite: „Does this file contain a planned change?“ (Enthält diese Datei eine geplante Änderung?) Die Stammdaten zeigen immer das Netz von heute. Antworten Sie mit Ja, kommt die Datei deshalb in ein [Projekt](#plan-the-grid-of-the-future).

Für die Schritte 4 und 5 verwenden Sie „Import models“. Achten Sie zuerst auf das Feld „Content“ (Inhalt). Normalerweise steht dort „as the header tells“, der Server richtet sich also nach dem Header. Vorsicht beim älteren Header `md:FullModel`: Damit kann eine Boundary für CGMES 3.0 wie ein Netz aussehen. Wählen Sie für eine solche Datei „boundary“ und für gemeinsame Daten mit diesem Header „common data“.

Jede Datei und jedes Archiv wird zu einem **Commit**: einer Version mit Autor, Zeit und Nachricht. Überschrieben wird nichts. Die Seite „History“ listet alle Commits auf, und „Models“ zeigt, welche Modelle es für welchen Zeitpunkt gibt.

**Wann können Sie Ihre Dateien löschen?** Die Seite zeigt den Zustand jeder Datei. Zuerst liest der Server die Datei. Dann ist sie *readable* (lesbar): Sie und Ihre Kollegen können schon mit den Daten arbeiten, während der Server sie noch auf seine Festplatte schreibt. Erst *saved* (gespeichert) bedeutet, dass die Daten auch einen Stromausfall überstehen. Bewahren Sie Ihre Dateien also so lange auf. Die Seite muss nur offen bleiben, bis der Server alle Dateien hat.

Manchmal schlägt das Speichern fehl, zum Beispiel wenn der Server im falschen Moment ausfällt. Die Daten verschwinden dann wieder, und die Datei ist *not saved* (nicht gespeichert). Die Seite nennt den Grund, und Ihre Startseite erinnert Sie eine Woche lang daran. Senden Sie dieselben Dateien noch einmal, und die Erinnerung verschwindet. Enthält Ihr ZIP-Archiv fehlerhafte Dateien, wird gar nichts importiert. Eine Tabelle zeigt dann, was an welcher Datei nicht stimmt.

Was, wenn zwei Kollegen je eine [Differenz](./differences) senden und beide von derselben Version ausgegangen sind? Bei der üblichen Regel „Die letzte Datei gewinnt“ geht die Arbeit des ersten verloren, und niemand merkt es. cimnemom dagegen hält die zweite Datei an. Ein Klick auf „Combine the changes“ zeigt, was sie enthält, und „Save into main“ führt die Änderungen der beiden Kollegen zusammen. Nur wenn beide denselben Wert geändert haben, müssen Sie entscheiden.

**Ein Import hat Vorrang.** Sie haben eine Leitung in `main` korrigiert, und dann kommt die nächste Lieferung ohne Ihre Korrektur? Dann gelten die neuen Daten, und Ihre Korrektur steht nur noch in der Historie. Eine Warnung gibt es nicht. Machen Sie eigene Änderungen also nicht dort, wo die Lieferungen ankommen. Arbeiten Sie in dieser Reihenfolge:

1. Machen Sie Ihre Änderungen in einem eigenen Branch. Am besten eignet sich ein [Projekt](#plan-the-grid-of-the-future).
2. Importieren Sie neue Daten in den übergeordneten Branch, meistens `main`.
3. Klicken Sie im Projekt auf „Update from main“. Damit bauen Ihre Änderungen auf den neuen Daten auf. Haben beide Seiten denselben Wert geändert, entscheiden Sie.
4. Führen Sie das Projekt mit dem übergeordneten Branch zusammen. Jetzt enthalten die neuesten Daten Ihre Änderungen.

Warum ein Projekt und nicht einfach ein Branch? Für eine kleine Korrektur reicht ein Branch. Stammdaten kennen keine Zeitpunkte, also gilt Ihre Korrektur auch nächste Woche noch. Ein Projekt kann mehr: Es hat ein Datum und die Schaltfläche „Update from main“, und es warnt Sie, wenn jemand anders mit denselben Objekten etwas vorhat.

Sie haben noch keine Daten für morgen? In einer Studie können Sie am Ende der Seite „Models“ die Eingaben eines Zeitpunkts auf einen neuen Szenariozeitpunkt kopieren. Die Lasten von heute sind ein guter Anfang für morgen.

## Daten finden und verstehen {#find-and-understand-data}

*Das Problem: Ein Leistungsschalter steht in mehreren Dateien, und keine davon erzählt die ganze Geschichte.*

Drei Wege führen zu einem Objekt:

- **Die Suche** findet Objekte nach Name, Typ oder Identifikator. Schon beim Tippen erscheinen die ersten Vorschläge: „line“ liefert alle Leitungsabschnitte. Ein Stern steht für beliebigen Text, zum Beispiel `T1*`. Die Taste `/` öffnet die Suche auf jeder Seite.
- **„Data“** zeigt zuerst die üblichen Betriebsmittel mit ihrer Anzahl und danach alle Typen. Ein allgemeiner Typ umfasst auch die speziellen: Unter „Energy consumer“ finden Sie auch die Lasten vom Typ „Conform load“. Wählen Sie einen Typ, um seine Objekte zu sehen. „Show as a table“ zeigt sie mit den Spalten, die Sie haben möchten.
- **„Grid structure“**, eine Ansicht von „Data“, führt von einer Region zu ihren Umspannwerken und Spannungsebenen.

Die Kollegen mit dem Kartensystem sagen nicht „T1“, sondern „4711“. Unter „Import and export“ können Sie für jedes System eine Liste solcher Namen laden. Die Suche findet den Transformator dann auch als 4711, und seine Seite zeigt beide Namen. Die Liste verrät noch mehr: Gibt es zu einem Namen kein Objekt, klafft zwischen den beiden Systemen eine Lücke.

Die Seite eines Objekts setzt die [Profile](./profiles) wieder zusammen. Die erste Tabelle, meistens „Core Equipment“, stammt aus dem Profil, in dem das Objekt angelegt ist, und die anderen ergänzen weitere Werte. Neben jedem Wert steht ein Schlüsselwort wie EQ oder SSH. Namen mit gepunkteter Linie haben eine Beschreibung aus dem Schema. Ganz unten sehen Sie, welche Objekte auf dieses hier verweisen.

„Diagrams“ zeigt dieselben Objekte als Bild, wenn die Daten [DL oder GL](./exchange#a-drawing-and-a-map) enthalten. Mit „Make a diagram“ entsteht aus den Verbindungen in den Daten ein neues Schaltbild.

## Ändern und speichern {#change-and-save}

*Das Problem: Eine halb fertige Änderung darf die Kollegen nicht stören.*

Öffnen Sie als `mona` eine Leitung und klicken Sie auf „Edit“. Sie arbeiten jetzt in einer privaten Kopie. Ändern Sie den Widerstand und klicken Sie auf „Add to your changes“. Der alte Wert bleibt neben dem neuen sichtbar, und bei einer starken Abweichung wird der neue markiert. Ein Komma an der falschen Stelle passiert schließlich jedem einmal. Ändern Sie so viele Objekte, wie Sie möchten. Wenn sich viele Änderungen gleichen, geht es mit „Show as a table“ schneller. Für Hunderte von Objekten [nehmen Sie eine Tabellenkalkulation](#work-with-a-spreadsheet).

Fehlt noch ein Objekt? Beim Bearbeiten zeigt die Seite eines Umspannwerks die Liste „Add a part“. Wählen Sie, was Sie brauchen, zum Beispiel eine Spannungsebene. Das neue Objekt ist dann schon mit seinem Umspannwerk verbunden.

In der Kopfzeile steht jetzt auf jeder Seite der Link „Your changes“ mit der Anzahl Ihrer Änderungen. Klicken Sie darauf, wenn Sie fertig sind. Die Seite „Your changes“ zeigt jedes geänderte Objekt, und Sie können jede Änderung einzeln rückgängig machen oder mit „Discard …“ alle verwerfen. Wenn alles stimmt, schreiben Sie eine Nachricht und klicken auf „Save into main“. Alle Änderungen zusammen werden zu einem Commit. Übrigens: Wenn Sie angemeldet sind, finden Sie Ihre Änderungen auch in einem anderen Browser wieder.

Nur ein Model manager darf `main` ändern. Die Änderungen von `mona` kommen deshalb in einen neuen Branch, und die Seite schlägt einen Namen dafür vor. Ein [Branch](./parallel-plans#do-it-every-day) ist eine eigene Reihe von Versionen, die einen Namen hat und neben `main` herläuft.

Was, wenn jemand denselben Wert geändert hat, bevor Sie gespeichert haben? Der Server speichert nichts und zeigt beide Seiten. Sie wählen den richtigen Wert. Das ist der [Drei-Wege-Merge](./parallel-plans#put-the-changes-together), mit einem Menschen für den schwierigen Teil.

Ist Ihnen ein Fehler passiert? Solange Sie noch nicht gespeichert haben, zeigt die Seite „History“ jeden einzelnen Schritt, und die letzten können Sie dort vollständig zurücknehmen. Ein gespeicherter Commit bleibt dagegen in der Historie, denn vielleicht arbeiten andere schon damit. Mit „Undo“ machen Sie auch ihn rückgängig: Die Seite zeigt zuerst, was sich dadurch ändert, und legt dann einen neuen Commit mit den umgekehrten Änderungen an. Hat ein späterer Commit denselben Wert geändert, entscheiden Sie, welcher Wert richtig ist.

## Mit einer Tabellenkalkulation arbeiten {#work-with-a-spreadsheet}

*Das Problem: Zweihundert neue Lasten stehen in einer Liste, und niemand möchte zweihundert Formulare ausfüllen.*

Öffnen Sie unter „Data“ einen Typ und klicken Sie auf „Show as a table“. Die Gruppe „CSV file“ verbindet diese Tabelle mit Ihrer Tabellenkalkulation:

1. Klicken Sie auf „Export“. Gibt es noch keine Objekte dieses Typs, nehmen Sie „Empty file“: eine leere Datei mit allen Spalten, die das Schema kennt.
2. Ändern Sie die Datei in Ihrer Tabellenkalkulation.
3. Klicken Sie auf „Edit“ und danach auf „Import“.

Was dann passiert, bestimmen Sie in der Datei:

| Sie möchten | Schreiben Sie |
|---|---|
| Einen Wert ändern | Den neuen Wert in seine Zelle |
| Einen Wert löschen | Nichts. Leeren Sie einfach die Zelle. |
| Ein Objekt hinzufügen | Eine neue Zeile mit leerem `Identifier` |
| Ein Objekt löschen | `delete` in die Spalte `Action` |

Wenn in der Datei eine Zeile fehlt, wird im Netz nichts gelöscht. Sie können also ruhig nur die zehn Zeilen behalten, die Sie interessieren.

Eine neue Last muss zu einer Spannungsebene gehören. Statt des Identifikators der Ebene dürfen Sie auch ihren Namen eintragen, sofern ihn keine andere Ebene hat. Die Spalten, die mit „Name of“ beginnen, sind nur eine Lesehilfe. Der Import ignoriert sie.

Schreibt Ihre Tabellenkalkulation `0,5` und nicht `0.5`? Dann wählen Sie vor dem Export und vor dem Import „Decimal comma“ (Dezimalkomma). Eine Zahl wie `1.500` lehnt die Seite dann ab. Sind das eineinhalb oder eintausendfünfhundert? Wer da rät, liegt in der Hälfte der Fälle daneben.

Bevor sich etwas ändert, sehen Sie eine Vorschau: wie viele Objekte neu, geändert, gelöscht oder unverändert sind, und dazu jede Änderung in einer Tabelle. Ist eine Zelle falsch, wird nichts importiert, und die Seite nennt Zeile und Spalte. „Add to your changes“ übernimmt alles als einen Schritt in Ihre private Kopie.

Vorsicht bei neuen Zeilen: Wenn Sie dieselbe Datei zweimal importieren, haben Sie alle neuen Lasten doppelt. Die Seite warnt Sie davor. Um die neuen Lasten später zu ändern, exportieren Sie die Tabelle noch einmal. Dann haben auch sie Identifikatoren.

## Validieren {#validate}

*Das Problem: Ein Wert kann den richtigen Typ haben und trotzdem Unsinn sein.*

Gehen Sie zu „Validation“, wählen Sie einen Regelsatz und klicken Sie auf „Validate the data“. Ein **Regelsatz** (rule set) ist eine Gruppe von [SHACL-Shapes](./validate-the-breakers) für eine Aufgabe. Der Bericht fasst die Befunde in Gruppen zusammen, und jeder führt zu seinem Objekt.

Die Demo enthält einige Beispielregeln. Eine davon sagt, dass ein Kurzzeitgrenzwert nicht niedriger sein darf als der dauerhafte Grenzwert. Dieses Problem kennen Sie aus [Zahlen, die lügen](./numbers#is-the-line-overloaded).

Auf der Seite „Rules“ fügt ein Model administrator die Shapes von ENTSO-E oder andere hinzu. Dort legt man auch fest, wann ein Regelsatz läuft. Er kann im Hintergrund laufen, oder er kann eine Aktion stoppen, wenn er einen Fehler findet.

Ein Bericht ohne Befunde bedeutet nicht, dass das Netz richtig ist. Er bedeutet, dass [diese Regeln](./validity) nichts gefunden haben.

## Quality Gates {#quality-gates}

*Das Problem: „Ist das Netz gut genug?“ Gut genug wofür?*

Ein Netz ohne Kurzschlussdaten ist für eine Schutzstudie nutzlos, für eine Lastflussberechnung aber perfekt. Eine einzige Antwort für alle Zwecke genügt also nicht. Ein **Quality Gate** beantwortet die Frage für einen bestimmten Zweck. Es ist ein Regelsatz mit einer Kennzeichnung, zum Beispiel „Ready for power flow“ (bereit für die Lastflussberechnung).

Die Demo hat für jede Art von Daten ein Gate. „Structure of the grid“ prüft den Aufbau des Netzes in den Stammdaten und in den Projekten. „Ready for power flow“ prüft die Studie: Hat jede Last eine Leistung? Bei den Stammdaten der Demo wäre diese Frage sinnlos, denn dort hat keine Last eine. Wofür ein Gate gilt, steht in seinem Feld „Applies to“.

Die Seiten „Start“, „Validation“, „Your changes“, „Review“ und die Seite eines Commits zeigen jedes Gate mit einer dieser Antworten:

| Status | Was er sagt |
|---|---|
| ✔ Passed (bestanden) | Die Regeln dieses Gates haben nichts gefunden, was Sie aufhält. Die Seite sagt auch, wie viele Sätze von Shapes ausgewertet wurden und wie viele Regeln ausgeschaltet sind. |
| ✖ Not passed (nicht bestanden) | Eine Regel hat ein Problem gefunden oder ist selbst auf einen Fehler gelaufen, oder nötige Daten fehlen. Dazu gehört auch eine Boundary, auf die Ihr EQ verweist und die niemand importiert hat. |
| ▲ Out of date (veraltet) | Es gibt einen Bericht, aber danach haben sich die Daten oder die Regeln geändert. |
| ○ Not examined (nicht geprüft) | Niemand hat diese Daten validiert, oder es gibt keine Regeln dafür. |
| … Running (läuft) | Einen Moment Geduld. |
| – You cannot read all data of this gate (nicht alle Daten sind für Sie lesbar) | Ein Teil der Daten ist für Sie verborgen. Deshalb kann Ihnen niemand versprechen, dass alles in Ordnung ist. |

„Validate“ prüft alle Gates, für die es keine aktuelle Antwort gibt. Enthält Ihr Dataset mehr als ein Netz, hat jedes Netz seine eigene Zeile. Enthält es viele Zeitpunkte, öffnen Sie auf der Seite „Validation“ den Bereich „All authorities and times“. Dort sind alle einzeln aufgeführt.

### Ein Gate anlegen {#make-a-gate}

Dafür brauchen Sie das Recht „Rules“. Ein Model administrator hat es immer und kann es Ihrer Rolle auf der Seite „Permissions“ geben. Gehen Sie zu „Rules“. Unter den Regelsätzen stehen zwei Entwürfe: einer für die Lastflussberechnung und einer für den Kurzschluss. Beide sind für Studien gedacht, denn sie brauchen Werte für einen bestimmten Zeitpunkt. Ein Entwurf wählt die Shapes in Ihrem Dataset nach ihren Profilen aus. Er weiß nichts über Ihre Arbeit, und er bewirkt nichts, solange Sie ihn nicht speichern. Prüfen Sie ihn also wie den Vorschlag eines neuen Kollegen.

Ein Gate aus einem Entwurf wird anfangs nicht von selbst aktiv: Eine neue Antwort gibt es erst, wenn jemand auf „Validate“ klickt. Wenn Sie die Antwort nach jeder Änderung sehen möchten, öffnen Sie die Einstellungen des Gates und setzen „Each commit on a branch“ auf „in the background“. Der Server prüft dann, während Sie weiterarbeiten.

Hat das Dataset keine Shapes für die nötigen Profile, sagt die Seite, welche fehlen. In der Demo mit ihren wenigen Regeln ist das so. Fügen Sie dann zuerst die Shapes von ENTSO-E hinzu.

### Wenn eine Regel zu streng ist {#when-a-rule-is-too-strict}

Veröffentlichte Regeln sind für alle da. Manchmal hält Sie eine davon aus einem Grund auf, der für Ihre Arbeit keine Rolle spielt. Ändern Sie dann nicht die Datei, sondern geben Sie der Regel in Ihrem Gate einen **eigenen Schweregrad** (own severity):

- Für eine einzelne Regel öffnen Sie einen Bericht. Neben jeder Gruppe von Befunden steht ein Feld mit dem Schweregrad. Wählen Sie einen anderen, begründen Sie das kurz und speichern Sie.
- Für viele Regeln öffnen Sie den Regelsatz auf der Seite „Rules“. Filtern Sie die Liste, wählen Sie die Regeln aus und setzen Sie den Schweregrad für alle.

„Warning“ und „Info“ lassen die Befunde sichtbar, halten aber nichts auf, wenn das Gate nur auf Verletzungen achtet. „Off“ (aus) geht weiter: Der Server sieht gar nicht erst nach. Ein Problem bleibt dann unentdeckt. Deshalb sagt das Gate immer, wie viele Regeln ausgeschaltet sind, und der Bericht nennt sie.

Sie müssen einen Grund angeben, und jeder Bericht zeigt ihn neben dem veröffentlichten Schweregrad, mit Ihrem Namen. In zwei Jahren wird jemand fragen, warum diese Regel nicht zählt. Vielleicht sind Sie es selbst.

Brauchen Sie eine strengere und eine lockerere Variante? „Copy“ erstellt ein zweites Gate mit denselben Schweregraden.

## Vier Augen sehen mehr als zwei {#ask-a-second-person}

*Das Problem: Die eigenen Fehler übersieht man.*

Sobald `mona` ihre Änderungen im neuen Branch gespeichert hat, öffnet sich die Seite „Review“ mit allen Änderungen des Branches. Auch der Titel steht schon da, er stammt aus ihrer Nachricht. `mona` klickt auf „Ask for a review“. Damit entsteht ein **Änderungssatz** (change set): ein Vorschlag mit einem Status und allen Kommentaren dazu.

Jetzt ist `max` an der Reihe. Auf seiner Seite „Start“ wartet der Änderungssatz schon. `max` liest die Änderungen und hat zwei Möglichkeiten:

- „Approve and merge“ bringt die Änderungen in den Branch `main`.
- „Reject“ schickt sie zurück. Den Grund muss er in einem Kommentar nennen.

Ändert `mona` ihren Branch in der Zwischenzeit, weist die Seite darauf hin. So gibt niemand etwas frei, was er nicht gesehen hat.

## Das Netz der Zukunft planen {#plan-the-grid-of-the-future}

*Das Problem: Ein neues Umspannwerk wird in drei Jahren fertig. Seine Daten braucht man schon jetzt, aber nicht im Netz von heute.*

Ein **Projekt** ist ein Plan mit einem Zieldatum und einem eigenen Branch. Gehen Sie zu „Projects“ und sehen Sie sich die Zeitachse der Demo an. Die Tabelle vergleicht jedes Projekt mit den anderen Daten. Zwei Spalten beantworten wichtige Fragen:

- „Parent“: Hat jemand dieselben Daten in `main` geändert?
- „Other projects“: Ändern zwei Pläne dieselben Objekte? In der Demo geben zwei Projekte dem Umspannwerk Alfavik verschiedene Namen. Öffnen Sie eines davon: Die Seite sagt, wer sich einigen muss und wie Sie den Konflikt lösen können.

Für einen eigenen Plan klicken Sie auf „New project“. Er bekommt einen neuen Branch, oder Sie wählen einen, der Ihre Änderungen schon enthält. Auf der Seite des Projekts bringt „Edit the grid“ Sie dorthin, und Sie bearbeiten die Daten wie gewohnt. Sobald es in `main` ein neueres Modell gibt, holen Sie es mit „Update from main“ in Ihr Projekt. Ein Model manager stimmt mit „Agree“ zu und übernimmt den Plan später in den übergeordneten Branch, wenn er Wirklichkeit wird.

Und wie sieht das Netz an einem bestimmten Tag aus? Klicken Sie in der Leiste oben auf „Today“ und wählen Sie ein späteres Datum. Die Termine der Projekte stehen schon in der Liste. Der Server geht von `main` aus und baut alle Projekte bis zu diesem Datum ein, auch solche, die erst geplant sind. Mit den gewohnten Seiten gehen Sie dann durch das Netz der Zukunft. Ändern können Sie es nicht, und auch `main` bleibt, wie es ist. In der Leiste steht, wie viele Projekte enthalten sind, welche sich nicht einbauen ließen und warum. Sie möchten sich nur auf Pläne verlassen, denen schon jemand zugestimmt hat? Dann klicken Sie auf „Show only agreed projects“.

Dieselbe Berechnung finden Sie auf der Seite „Projects“ unter „Future grid“. Von dort aus können Sie das Ergebnis auch gleich validieren.

Nach einiger Zeit löscht der Server dieses Netz. Wenn Sie es wieder brauchen, lassen Sie es einfach neu berechnen.

## Das Netz mit Zeitreihen verbinden {#connect-the-grid-with-time-series}

*Das Problem: In der Prognose heißt ein Generator `PLAN.NORTH.P`, im Netz heißt er G1, und nur ein Kollege weiß, dass beides zusammengehört.*

Fahrpläne, Prognosen und Messwerte liegen meistens in einer anderen Datenbank, und dort haben ihre Zeitreihen eigene Namen. Eine **Zuordnung** (mapping) hält fest, welche Zeitreihe zu welchem Wert im Netz gehört. In cimnemom sind das ganz normale Daten, mit dem Schlüsselwort `TSM`. Sie lassen sich also bearbeiten, prüfen und in der Historie verfolgen, wie eine Leitung oder eine Last.

Ein Model administrator bereitet das einmal vor. Auf der Seite „Datasets“ steht unter „Profiles from cimnemom“ eine Zeile für `TSM`. Ein Klick auf die Schaltfläche fügt das Profil und seine Regeln hinzu. Danach steht im Menü die Seite „Time series“.

Eine Zuordnung hat drei Arten von Objekten:

| Objekt | Was es sagt | Beispiel |
|---|---|---|
| Provider (Anbieter) | Welches System die Zeitreihe hat | `PLANS`, in der Gruppe `forecast` |
| Series (Zeitreihe) | Der genaue Name in diesem System | `PLAN.NORTH.P` |
| Target (Ziel) | Welche Eigenschaft welches Objekts den Wert bekommt | Die Wirkleistung von G1 |

Ein Ziel kann auch nur einen Teil einer Zeitreihe bekommen. Gilt ein Fahrplan für ein Kraftwerk mit zwei gleichen Maschinen, bekommt jede Maschine den Anteil 0,5. Außerdem gibt es einen Faktor, der die Einheit oder das Vorzeichen ändert. Ein Fahrplan mit positiven Zahlen für die Erzeugung braucht den Faktor −1, denn in CIM ist [Erzeugung negativ](./numbers#the-sign-is-a-direction).

Die Seite „Time series“ stellt dann die nützlichen Fragen. Was ist falsch? Eine Zeitreihe mit den Anteilen 0,5 und 0,4 verliert ein Zehntel ihrer Leistung. Was fehlt? Für jeden Typ sehen Sie, wie viele Objekte eine Zeitreihe haben, und in einer Studie auch, für wie viel Leistung noch keine da ist. Klicken Sie auf eine Zeile, und die größte Lücke steht oben. Mit „Connect“ legen Sie dafür ein neues Ziel an.

Es gibt noch einen zweiten Weg: Das Formular einer Last oder einer Maschine hat den Abschnitt „Values from series“. So kommen eine neue Maschine und ihr Fahrplan gemeinsam ins Netz, in einem Commit.

Ein Objekt ohne Zeitreihe ist nicht immer ein Fehler. Aber bei einer Maschine mit 500 MW, für die niemand einen Fahrplan hat, lohnt es sich nachzufragen.

::: info Noch nicht vollständig
cimnemom liest die Werte noch nicht aus der anderen Datenbank. Im Moment ist die Zuordnung eine Dokumentation, die ein Computer prüfen kann.
:::

## Etwas ohne Risiko ausprobieren {#try-something-without-a-risk}

*Das Problem: Wer „Was wäre, wenn?“ fragt, muss viel ändern, was hinterher niemand behalten möchte.*

Eine **Studie** ist eine getrennte Kopie des Netzes für einen Zeitraum, in einem eigenen Dataset. Wählen Sie die Stammdaten, gehen Sie zu „Studies“ und klicken Sie auf „New study …“. Zwei Fragen sind zu beantworten:

- **Welches Netz?** Das von heute, das eines Projekts oder das an einem späteren Datum.
- **Welche Daten für die einzelnen Zeitpunkte** („Data with times“)? Sie kommen aus Dateien, aus einer Lieferung oder aus einer anderen Studie. In der Demo wählen Sie „From a different study“ und dann `demo-study`. Ohne diese Daten weiß niemand, wie viel die Lasten verbrauchen. Stehen in Ihren Stammdaten typische Lasten? Dann springen diese überall dort ein, wo die Studie keine eigenen Werte hat, und die Seiten weisen Sie mit einem ▲ darauf hin.

Zeitraum und Namen schlägt die Seite vor. Sehen Sie kurz darüber und klicken Sie auf „Make the study“. Alles müssen Sie nicht kopieren: Unter „Only a part of the data“ können Sie Profile weglassen und nur einige Modellverantwortliche auswählen. In der Weboberfläche heißen sie „authorities“. Jeder ist für einen Teil des Modells zuständig, und wer das ist, steht im Header.

Die Startseite der Studie sagt Ihnen dann, was für eine Berechnung noch fehlt. Steht dort „Ready for a calculation“, fehlt nichts. Andernfalls nennt eine Liste die fehlenden Dateien und die Objekte ohne Werte, und jeder Eintrag führt dorthin, wo Sie das Fehlende ergänzen können.

Ändern Sie, was Sie möchten. Die Quelle bekommt davon nichts mit, und umgekehrt ändern neue Daten in der Quelle nichts an der Studie. „Compare“ zeigt, was Sie seit dem Kopieren geändert haben oder was in einer zweiten Studie anders ist. Auf der Seite „Compare“ steht das unter „Studies“.

Wenn Sie in einer Studie ein Objekt löschen, verschwinden seine Werte auch zu allen anderen Zeitpunkten, zum Beispiel seine Leistung in jeder Stunde. Bevor Sie auf „Delete“ klicken, zeigt die Seite, wie viele Werte und Zeitpunkte das betrifft. Ein einziges „Undo“ bringt alles zurück. Die Ergebnisse von Berechnungen bleiben, auch die zum gewählten Zeitpunkt, aber der Server weiß, dass sie veraltet sind. Wenn Sie neue brauchen, rechnen Sie noch einmal.

Wann nimmt man also was?

| Sie möchten | Verwenden Sie |
|---|---|
| Das Netz von heute korrigieren oder ändern | Einen Branch und ein Review |
| Eine Änderung für ein späteres Datum vorbereiten | Ein Projekt |
| Andere Annahmen für einen Tag oder eine Woche ausprobieren | Eine Studie |
| Einen Lastfluss berechnen | Eine Studie, auch für ein Projekt |

## Sehen, welche Versionen zusammengehören {#see-which-versions-belong-together}

*Das Problem: „Nimm die neueste Datei jedes Profils“ [ergibt ein falsches Bild](./model-header#the-result-that-is-too-old).*

Bei Stammdaten ist das einfach: Von jedem Modell gilt genau eine Version. Eine Studie dagegen kann viele Netze, Stunden und Versionen enthalten. Der **Kontext** ist der Teil, der gerade für Sie gilt. Die Leiste über jeder Seite mit Daten zeigt die Modellverantwortlichen und den Szenariozeitpunkt, und beides lässt sich dort ändern. Gibt es in der Studie Daten für die aktuelle Stunde, sehen Sie zuerst diese; in der Liste heißt sie „Now“. Sonst machen Sie bei dem Zeitpunkt weiter, den Sie zuletzt angesehen haben. Der Zeitpunkt steht immer in der Adresse: Ein Link, den Sie heute verschicken, zeigt also auch morgen noch dieselben Daten. Der Server geht dann so vor:

1. Er nimmt die neuesten Eingaben für diesen Zeitpunkt, zum Beispiel EQ und SSH.
2. Er folgt ihren Verweisen zu den anderen Modellen, die sie brauchen, zum Beispiel zur Boundary.
3. Er nimmt ein Ergebnis wie TP oder SV nur dann hinzu, wenn es aus genau diesen Eingaben entstanden ist.

Für die Boundary gilt [eine eigene Regel](./assembly#the-boundary-is-an-exception): Der Server nimmt die Version, die zum Szenariozeitpunkt gültig ist, auch wenn im Header eines Modells noch eine ältere steht. Auf der Seite „Context“ finden Sie dann einen Hinweis. Ein Problem gibt es erst, wenn ein Netz ein Objekt verwendet, das in dieser Version nicht mehr vorkommt.

Sobald Sie eine Last ändern, verschwindet das alte SV aus dem Kontext. Das ist kein Fehler, denn es enthält Spannungen für einen [Zustand, den niemand mehr annimmt](./power-flow#a-result-has-an-expiry-date). Die Seite warnt dann: „The data is not complete.“ (Die Daten sind nicht vollständig.) Der Link „Show the reasons“ öffnet die Seite „Context“. Sie zeigt die ausgewählten Modelle, die weggelassenen, die fehlenden und die Gründe.

Möchten Sie das alte Ergebnis mit seinen alten Eingaben sehen? Dann klicken Sie dort auf „Start from the newest SV“. Der Server beginnt jetzt beim Ergebnis und nimmt genau die Versionen, die es verwendet hat.

## Eine Lastflussberechnung ausführen {#calculate-a-power-flow}

*Das Problem: Die Daten haben sich geändert, und das Ergebnis passt nicht mehr.*

Eine Lastflussberechnung gibt es nur in einer Studie. Wählen Sie in der Demo also oben in der Leiste das Dataset `demo-study`. Sind Sie gerade in den Stammdaten, bietet Ihnen die Seite „Calculations“ an, eine Studie anzulegen.

Gehen Sie zu „Calculations“. Wählen Sie ein Netz und einen Zeitpunkt und sehen Sie sich die Parameter an. Zeigt die Seite schon ein Ergebnis, öffnen Sie das Formular mit „New calculation“. Die voreingestellten Werte sind ein guter Anfang. Klicken Sie dann auf „Calculate“. Die Berechnung läuft in einem getrennten Programm, einem **Modul**. cimnemom bringt ein Modul für PowSyBl mit, eine Open-Source-Bibliothek für Netzberechnungen. Wer den Server betreibt, kann ein zweites Modul für [Sparlectra](https://github.com/Welthulk/Sparlectra.jl) hinzufügen. Dann können Sie dasselbe Netz mit beiden berechnen und die Ergebnisse vergleichen.

Ist die Berechnung [konvergiert](./power-flow#did-it-converge), steht dort: „The power flow has a solution.“ (Die Lastflussberechnung hat eine Lösung.) Die großen Zahlen darunter beantworten die nächste Frage: Ist das Netz sicher? Die Tabelle „Violated limits“ (verletzte Grenzwerte) nennt dann jede überlastete Leitung und jede Spannung außerhalb ihrer Grenzen.

Mit „Show“ in einer Zeile sehen Sie das Objekt in einem Schaltbild, mit Farben für die Auslastung. Gibt es in Ihren Daten kein Schaltbild dieses Umspannwerks, zeichnet die Seite selbst eines.

Das Ergebnis sehen zunächst nur Sie. Was Sie damit machen, ist Ihre Entscheidung:

- „Open“ zeigt es mit allen gewohnten Seiten.
- „Adopt into …“ übernimmt es in Ihre Änderungen, Ihren Branch oder einen neuen Branch.
- „Discard“ verwirft es.

Die Dauer, die Parameter und weitere Zahlen stehen unter „Details“.

Um den [Ausfall einzelner Elemente](./power-flow#what-if-a-line-fails) zu untersuchen, wählen Sie „Outages (N-1)“ als Berechnung. Das Ergebnis ist eine Liste, die mit den schwersten Ausfällen beginnt. Die Berechnung ändert keine Daten. Während das Modul arbeitet, zeigt ein Balken, wie viele Ausfälle schon berechnet sind.

Gibt es keine Lösung, nennt die Seite den Grund. Enthalten die Daten viele Szenariozeitpunkte, kann eine Berechnung einige oder alle davon umfassen. Schlägt sie für einen Zeitpunkt fehl, laufen die anderen trotzdem weiter.

Bei vielen Zeitpunkten stellt sich noch eine zweite Frage: Wie lange dauert ein Problem? Eine Kurve zeigt die höchste Auslastung zu jedem Zeitpunkt. Darunter zeigen Balken für jedes Objekt mit einem verletzten Grenzwert, wann das Problem beginnt und endet, und nennen den schlimmsten Wert. Die Tabelle der Zeitpunkte beginnt mit dem schlimmsten und nicht mit Mitternacht. Klicken Sie auf die Kurve oder bewegen Sie sich mit den Pfeiltasten, und öffnen Sie das Netz zu diesem Zeitpunkt.

Aber Vorsicht: Bei mehr als 50 Problemen zu einem Zeitpunkt stehen nur die größten in der Liste. Die Seite sagt dann, dass die Balken nicht vollständig sind.

Und was steht *kurz vor* seinem Grenzwert? Ein Objekt ohne Balken kann trotzdem bei 99 % liegen. Unter den Balken finden Sie deshalb eine Tabelle mit einer Zeile je Objekt und einer Spalte je Stunde. Ganz oben stehen die verletzten Grenzwerte, und mit „near the limit“ sehen Sie, was knapp darunter liegt. Jede Stunde zeigt ihren schlimmsten Wert, damit keine kurze Spitze verloren geht. Klicken Sie auf die Stunde, und Sie sehen alle Viertelstunden. Die kleine Zeichnung neben den größten Problemen zeigt, wo sie liegen: Fünf Probleme rund um ein Umspannwerk haben oft eine gemeinsame Ursache.

Selbst rechnen müssen Sie dafür nicht: Die Seite „Results“ zeigt dasselbe aus den Daten, auch wenn die Ergebnisse aus der Datei eines anderen stammen. Sie nennt auch die Zeitpunkte, für die es kein Ergebnis gibt oder nur ein veraltetes, und schraffiert ihre Felder in der Tabelle. Denn „kein verletzter Grenzwert“ und „kein Ergebnis“ sind zwei sehr verschiedene Dinge. Aus demselben Grund zählt sie die Objekte, die sie nicht vergleichen konnte, zum Beispiel eine Leitung ohne Fluss in der Datei.

Einen ganzen Tag zu berechnen dauert eine Weile, aber Sie müssen nicht auf dieser Seite warten. Der Reiter „Your calculations“ listet alles auf, was Sie gestartet haben, in allen Datasets: was wartet, was läuft, was fehlgeschlagen ist und warum. Dort können Sie eine Berechnung auch abbrechen, zum Beispiel weil Sie den falschen Tag gewählt haben.

### Würde ein zweiter Transformator helfen? {#would-a-second-transformer-help}

In `demo-study` steht der Transformator CT31_T401 von Svedala mit mehr als 100 % seines Grenzwerts in der Tabelle. Öffnen Sie ihn, klicken Sie auf „Copy“ und geben Sie einen Namen ein. Die Seite zählt auf, was dazugehört: zwei Terminals, zwei Transformatorseiten, zwei Sätze von Grenzwerten. Alle bekommen neue Identifikatoren, und die Kopie hat dieselben Verbindungen. Genau das heißt „parallel“ in den Daten. Rechnen Sie noch einmal: Die Überlastung ist weg.

Das war ein schneller Versuch, und er bleibt in der Studie. Für einen echten Plan muss der Transformator in die Stammdaten. In der Demo hat das schon jemand erledigt: Wechseln Sie zu `demo` und öffnen Sie das Projekt „Second transformer in Stenforsen“. Klicken Sie auf „Make a study …“, übernehmen Sie Last und Erzeugung aus `demo-study`, und rechnen Sie. Die höchste Auslastung sinkt von rund 127 % auf 89 %, und kein Grenzwert ist mehr verletzt.

Die Studie weist auch darauf hin, dass einige Objekte noch keine Werte haben. Das stimmt, denn woher sollten die Messwerte für einen Transformator kommen, den es noch gar nicht gibt? Eine Lösung findet die Berechnung trotzdem. Aber bevor Sie den Transformator bestellen, sollten Sie die Werte ergänzen.

### Wo ist Platz für einen Solarpark? {#where-is-space-for-a-solar-park}

Jemand möchte 20 MW anschließen. Wo kann das Netz sie aufnehmen? Wählen Sie „Capacity for connections“ (Kapazität für Anschlüsse) als Berechnung und „GENERATION“ (Erzeugung) als neuen Anschluss. Das Modul probiert alle Spannungsebenen durch: Es erhöht die Leistung so lange, bis irgendwo der erste Grenzwert verletzt ist, an einer Leitung, einem Transformator oder bei einer Spannung. Die Tabelle zeigt die freie Kapazität in Megawatt und woran es bei mehr Leistung scheitert.

Steht dort „Also without the connection“, bedeutet das, dass der Grenzwert schon heute verletzt ist und Ihr Park es schlimmer macht. Manchmal ist aber gar kein Grenzwert der Grund:

- **Die Generatoren haben keine Reserve mehr.** Jemand muss die Leistung für eine neue Last liefern. Laufen alle Generatoren schon mit voller Leistung, liegt es nicht am Ort.
- **Keine Lösung mit mehr Leistung.** Die Berechnung findet keinen Netzzustand mit mehr Leistung. Achten Sie auf die Spannungen in der Nähe dieses Ortes.
- **Die größte untersuchte Leistung.** Die Suche endete bei dem Wert, den Sie eingegeben haben. Der Ort verträgt diese Leistung, und möglicherweise noch mehr.

Ein Netz ohne Grenzwerte in seinen Daten liefert immer die größte untersuchte Leistung. Das ist keine gute Nachricht, sondern ein Zeichen dafür, dass Daten fehlen. Auf das Megawatt genau sind die Zahlen auch nicht: Die Suche hört auf, sobald der Wert bis auf 2 % feststeht.

Lesen Sie die Zahlen mit Vorsicht. Jede davon setzt voraus, dass sonst niemand etwas anschließt. Zwei Parks, die einzeln kein Problem sind, können zusammen zu viel sein. Außerdem sind in dieser Rechnung alle Netzelemente in Betrieb: Fällt [eine Leitung aus](./power-flow#what-if-a-line-fails), ist weniger Platz.

### Was hat sich seit der letzten Stunde geändert? {#what-changed-since-the-last-hour}

Die Berechnung von gestern hatte eine Lösung, die von heute hat keine. Gehen Sie zu „Compare“ und wählen Sie unter „Versions and times“ die beiden Zeitpunkte. Die erste Tabelle nennt jede Eigenschaft, die anders ist: zum Beispiel die Wirkleistung von 73 Lasten, mit einer Summe von +2.084 MW. Klicken Sie auf die Zeile, und die größten Änderungen stehen oben. Meistens ist das Rätsel damit gelöst.

Dieselbe Seite vergleicht zwei Versionen oder die Ergebnisse von zwei Berechnungen. Ändern Sie einen Parameter, rechnen Sie noch einmal und klicken Sie auf „Compare“.

### Woher die Zahlen kommen {#where-the-numbers-come-from}

In der Historie stehen das Modul, seine Version, die geänderten Parameter und die Version der Eingaben. So können Sie auch nächstes Jahr noch sagen, woher die Zahlen kommen.

## Routine einem Workflow überlassen {#let-a-workflow-do-the-routine}

*Das Problem: kopieren, validieren, rechnen. Jeden Morgen dieselben drei Schritte, und einer davon wird immer vergessen.*

Ein **Workflow** ist eine Liste von Schritten, die der Server für Sie ausführt. Sie starten ihn und schließen den Browser. Der Server macht weiter, auch nach einem Neustart. Workflows stehen auf der Seite „Workflows“.

Es gibt zwei Arten von Workflows, denn es gibt auch zwei Arten von Daten:

| Daten | Was ihre Workflows können |
|---|---|
| Stammdaten: das Netz ohne Bezug zu einem bestimmten Tag | Die Daten validieren, auf `main` oder auf dem Branch eines Projekts |
| Eine Studie: eine Kopie für einen Zeitraum | Die Kopie erstellen, sie validieren und Lastflüsse, Ausfälle oder freie Kapazität berechnen |

Sie sehen nur die Workflows, die zu Ihrem Dataset passen. So kann niemand aus Versehen eine Lastflussberechnung mit Stammdaten starten. Stammdaten enthalten ja keine Lasten für einen bestimmten Zeitpunkt.

Einen Workflow für Studien bringt jedes Dataset schon mit: „Basic steps for a study“ (die Grundschritte für eine Studie). Er kopiert die Stammdaten und validiert sie. Danach fragt er zwei kleine Programme. Das erste sagt, welche CGMES-Version in der Studie steckt. Das zweite sagt, ob es schon für jeden Zeitpunkt berechnete Spannungen gibt. Nur wenn ein Ergebnis fehlt, berechnet der Workflow den Lastfluss.

In der Demo darf ein Workflow erst etwas tun, wenn die Administration zustimmt. Öffnen Sie also als `ada` die Seite dieses Workflows, ergänzen Sie die fehlende Berechtigung und geben Sie die Definition frei.

Schlüpfen Sie jetzt in die Rolle von `mona`, und legen Sie eine Studie zu `demo` an, mit Last und Erzeugung aus `demo-study`. Im Feld „After the copy“ (nach dem Kopieren) ist der Workflow schon ausgewählt. Wählen Sie den Modellverantwortlichen für das Ergebnis und klicken Sie auf „Make the study“. Sie landen auf der Seite des **Laufs** (run): einer einzelnen Ausführung des Workflows. Zu jedem Schritt steht dort, was er macht, wie lange er braucht und was er gefunden hat, mit einem Link zum Commit, zu den Berichten oder zur Berechnung. Bis der Lauf fertig ist, erinnert jede Seite der Studie daran, dass sich die Daten noch ändern können.

Die neue Studie hat die Lasten der anderen übernommen, aber nicht deren Ergebnisse. Die gehören zu einer anderen Kopie des Netzes, also berechnet der Workflow den Lastfluss. Starten Sie nun denselben Workflow in der neuen Studie noch einmal, und zwar auf der Seite „Workflows“. Diesmal steht beim Lastfluss „not necessary“ (nicht nötig), und der Grund gleich dabei: Für jeden Zeitpunkt gibt es ein Ergebnis. Ändern Sie eine Last und starten Sie ihn ein drittes Mal, dann rechnet der Server wieder. Das alte Ergebnis zählt jetzt nicht mehr.

Ein Lauf kann auch **erfolgreich, aber mit Anmerkungen** enden (successful, with remarks). Dann ist etwas passiert, das Sie sich ansehen sollten, zum Beispiel ein Fehler in den Daten, der die übrigen Schritte nicht aufgehalten hat.

### Eigene Schritte {#your-own-steps}

Als `ada` können Sie weitere Workflows hinzufügen. Mit „Example for master data“ und „Example for studies“ speichern Sie zwei kleine JSON-Dateien, die Sie nach Belieben anpassen können. Mit „Add files“ kommen sie in das Dataset. Das geht auch mit „Basic steps for a study“: Lassen Sie die Validierung weg, oder lassen Sie Sparlectra statt PowSyBl rechnen. Dafür ändern Sie nur ein einziges Wort in der Datei. Wie beides geht, zeigt die [Anleitung](https://github.com/arne-bdt/cimnemom/blob/main/backup/docs/module-tutorial.md#exchange-or-delete-a-step) (auf Englisch). Stimmt etwas nicht, wird nichts gespeichert, und eine Tabelle zeigt, in welchem Schritt welches Problem steckt.

Ein Schritt kann auch ein Programm fragen, das Sie selbst geschrieben haben. Die beiden mitgelieferten sind nur rund hundert Zeilen lang, und ein neues besteht zum größten Teil aus einer einzigen SPARQL-Abfrage. In der [Anleitung](https://github.com/arne-bdt/cimnemom/blob/main/backup/docs/module-tutorial.md) bauen Sie Schritt für Schritt eines.

### Wenn ein Lauf fehlschlägt {#when-a-run-fails}

Ein Lauf hält beim ersten Schritt an, der fehlschlägt, und nennt den Grund. Meistens liegt es an den Daten. Eine Lastflussberechnung ist nicht viel wert, wenn eine Leitung einen negativen Widerstand hat.

Korrigieren Sie die Daten und klicken Sie auf „Continue“. Was schon fertig ist, bleibt fertig, und die übrigen Schritte verwenden Ihre korrigierten Daten. Möchten Sie einen Schritt wiederholen, der erfolgreich war? „Do again“ startet ihn noch einmal, zusammen mit allem, was danach kommt. Vorher zeigt Ihnen die Seite, welche Schritte das sind.

„Continue“ behält, was Sie am Anfang eingegeben haben. Wenn Sie den falschen Modellverantwortlichen gewählt haben, nehmen Sie stattdessen „Start a new run with different inputs“. Das Formular enthält noch Ihre alten Werte, und die Studie bleibt dieselbe.

„Runs“ zeigt die Läufe aller Datasets, die Sie sehen können. Ihre eigenen Läufe können Sie dort abbrechen. Die Daten der fertigen Schritte bleiben.

## Modelle versenden {#send-it-to-somebody}

*Das Problem: Der Empfänger muss genau wissen, was Sie gesendet haben.*

Gehen Sie zu „Import and export“ und dort zu „Export“. Wählen Sie die Modellverantwortlichen und in einer Studie auch den Zeitpunkt, und klicken Sie auf „Export“. Sie bekommen ein Archiv mit CIMXML-Dateien für alle Modelle des Kontexts. Enthalten die Daten viele Szenariozeitpunkte, können Sie einen ganzen Tag wählen: Ein Archiv enthält dann alle Stunden.

Manche Daten sind nur für die eigenen Kollegen bestimmt, zum Beispiel die Namen interner Systeme. Wer den Server betreibt, kann solche Profile als intern kennzeichnen. Ein Export lässt sie dann weg, und die Seite nennt sie. Wenn der Empfänger solche Daten haben darf, nehmen Sie das Profil für diese eine Datei wieder dazu. Der nächste Export lässt es erneut weg.

Für alle Stunden einer Studie gehen Sie zu „Studies“ und klicken auf „Export …“. Dabei wägen Sie Größe gegen Sicherheit ab. Vollständige Modelle ergeben die größte Datei, dafür kommt jede Stunde ohne die anderen aus. Speichert man für jede Stunde nur die Differenz zur Stunde davor, ist die Datei meistens am kleinsten, aber eine verlorene Stunde macht alle Stunden danach unbrauchbar. Differenzen zur ersten Stunde sind ein Mittelweg: Nur die erste Stunde jedes Modellverantwortlichen darf nicht verloren gehen.

Erst ein Export gibt einem geänderten Modell einen neuen Identifikator und eine neue Versionsnummer. Ihre zwanzig kleinen Commits davor gehen niemanden etwas an. Hat sich nichts geändert, bekommen Sie dieselben Modelle noch einmal, mit denselben Identifikatoren.

Mit „Only differences“ bekommen Sie [Differenzmodelle](./differences). Wenn Sie Daten an mehrere Empfänger senden, geben Sie bei jedem Export den Namen des Empfängers ein. Der Server merkt sich dann, wer was hat, und eine Datei enthält genau das, was diesem Empfänger fehlt. Ist unterwegs eine Datei verloren gegangen? Dann wählen Sie den letzten Export, der angekommen ist. Eine einzige Datei bringt den Empfänger auf die neueste Version, und alles, was Sie später senden, passt wieder. Sind die Daten für eine andere RDF-Datenbank bestimmt, wählen Sie JSON-LD oder Jelly als Format.

## Die Demo stoppen {#stop-the-demo}

```sh
docker compose -f backup/compose.demo.yaml down
```

Ihre Änderungen bleiben für den nächsten Start erhalten. Mit der Option `--volumes` löscht der Befehl auch sie.

*Quelle: die [Dokumentation von cimnemom](https://github.com/arne-bdt/cimnemom/tree/main/backup/docs). Die Ideen von Versionen, Änderungssätzen und Projekten stehen auch im ENTSO-E CIM-based Network Model Management Implementation Guide, Version 1.0.*
