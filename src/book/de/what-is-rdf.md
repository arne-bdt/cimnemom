---
original: "6d872f85e10c"
---

# Alles ist ein Triple

CIM liefert die Wörter. Jetzt brauchen wir Sätze.

CIM-Daten sind RDF. RDF steht für Resource Description Framework und kann genau einen Trick: Es sagt alles in Sätzen aus drei Teilen.

| Subjekt | Prädikat | Objekt |
|---|---|---|
| die 50-kV-Ebene | liegt im Umspannwerk | Hammarvattnet |
| Hammarvattnet | ist ein | Umspannwerk |
| Hammarvattnet | hat den Namen | "HAMMARVATTNET ST3" |

Ein solcher Satz heißt Triple. Es gibt keine Tabellen, keine Spalten und keine verschachtelten Datensätze. Das Betriebsmittelmodell von Svedala ist ein Haufen aus 47.725 Triples und sonst nichts.

## Ein Umspannwerk aus der Nähe {#look-at-one-substation}

Diese Abfrage sucht jedes Triple, das Hammarvattnet erwähnt, egal auf welcher Seite.

<cim-example src="triples-of-hammarvattnet.rq"></cim-example>

Das Umspannwerk selbst weiß sehr wenig: seine Klasse, seinen Namen, seinen Identifikator und seine Region. Eine Liste seiner Spannungsebenen hat es nicht. Die Spannungsebenen verweisen auf das Umspannwerk, und das genügt. Eine Frage kann einem Pfeil in beide Richtungen folgen.

Wer Objektmodelle gewohnt ist, wundert sich darüber. In CIM steht der Verweis meistens auf der „n“-Seite einer Beziehung. Die Kinder eines Objekts findet man also in den Triples *der Kinder*.

## Dinge und Werte {#things-and-values}

An der Stelle des Objekts kann zweierlei stehen:

- **Eine IRI**, zum Beispiel `uuid:090b0ce5-…`. Sie ist der Identifikator eines Dings. Andere Triples können mehr darüber sagen.
- **Ein Literal**, zum Beispiel `"HAMMARVATTNET ST3"`. Es ist ein Wert: ein Text, eine Zahl, ein Datum oder ein Wahrheitswert. Hier endet die Spur.

IRIs sind lang. Die Tabelle kürzt sie ab: `uuid:` steht für `urn:uuid:`, und `cim:` steht für `http://iec.ch/TC57/CIM100#`. Den vollen Text sehen Sie, wenn Sie mit der Maus auf eine Zelle zeigen. In einer Abfrage macht `PREFIX` dieselbe Abkürzung.

Triples mit einer gemeinsamen IRI hängen zusammen. So entsteht ein Graph. Niemand musste ihn als Graphen entwerfen. Er entsteht, weil zwei Sätze vom selben Ding handeln.

## Ordner für Triples {#folders-for-triples}

Ein Netzmodell hat mehrere Dateien, und wir möchten wissen, welches Triple aus welcher Datei stammt. RDF hat dafür ein Werkzeug: den **benannten Graphen** (named graph). Das ist eine Menge von Triples mit einem Namen, wie ein Ordner. In diesem Buch folgen die Namen immer demselben Muster:

| Graph | Inhalt |
|---|---|
| `cgmes:model:EQ` | Die Betriebsmittel des Netzes. `SSH`, `TP` und `SV` haben eigene Graphen. |
| `cgmes:header:EQ` | Der Header der Betriebsmitteldatei |
| `cgmes:schema:EQ` | Das [Wörterbuch](./dictionary) des EQ-Profils |

`GRAPH cgmes:model:EQ { … }` in einer Abfrage heißt: Suche in diesem Ordner. Deshalb steht es in fast jedem Beispiel. Eine Abfrage, die keinen Graphen nennt, findet hier nichts.

## Eine Abfrage kann auch Triples schreiben {#a-query-can-write-triples-too}

`CONSTRUCT` liefert keine Tabelle. Es liefert neue Triples. Hier bauen wir eine Abkürzung von jedem Leistungsschalter zu seinem Umspannwerk:

<cim-example src="new-triples.rq"></cim-example>

Das Prädikat `ex:standsIn` („steht in“) gab es bis eben nicht. Wir haben es erfunden, und RDF hatte nichts dagegen. Diese Freiheit ist nützlich, und sie ist auch der Grund, warum es später [Regeln](./validate-the-breakers) braucht.

::: tip Zum Ausprobieren
Drehen Sie den Pfeil um. Ändern Sie die erste Zeile in `CONSTRUCT { ?substation ex:contains ?equipment }`. Ändern Sie danach `cim:Breaker` in `cim:Disconnector`. Wie viele Trennschalter hat Hammarvattnet?
:::

Weiter: [Leistungsschalter finden](./find-the-breakers)
