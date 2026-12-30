---
original: "1025a2571b01"
---

# Das eigene Netz verwenden

Svedala ist ein netter Ort, aber Sie haben ein echtes Netz. Diese Seite verbindet die Beispiele mit Ihren Daten.

Ihr Modell bleibt auf Ihrem Computer. Das Buch sendet Ihre Abfragen an die Adresse, die Sie eingeben, und sonst nirgendwohin.

## Ein SPARQL-Server ist nötig {#you-need-a-sparql-server}

Ein SPARQL-Server lädt RDF-Daten und beantwortet Abfragen über HTTP. Zwei, die gut zu diesem Buch passen:

| Server | Gut für |
|---|---|
| [cimnemom](https://github.com/arne-bdt/cimnemom) | CIMXML-Dateien, so wie sie sind. Er kennt Modell-Header, Differenzmodelle und Datentypen und behält jede Version. Das Projekt ist jung, also eher etwas für Experimente. |
| [Apache Jena Fuseki](https://jena.apache.org/documentation/fuseki2/) | RDF aller Art. Er ist ausgereift und weit verbreitet. |

## Mit cimnemom {#with-cimnemom}

Wie man den Server startet, zeigt die [README](https://github.com/arne-bdt/cimnemom#readme). Dateien lädt man auf der Seite „Import and export“ der [Weboberfläche](./work-with-cimnemom#bring-in-your-data) oder mit den Befehlen aus dem [Leitfaden für Clients](https://github.com/arne-bdt/cimnemom/blob/main/docs/client-guide.md#first-steps). Zuerst kommen die RDFS-Dateien Ihrer Profile. Sie sagen cimnemom, welche Werte Zahlen sind und welche [Text](./numbers). ENTSO-E veröffentlicht sie für [CGMES 3.0](https://github.com/entsoe/CGMES-AP) und für die [Network Codes](https://github.com/entsoe/NC-AP).

cimnemom verwendet dieselben Graphnamen wie dieses Buch: `cgmes:model:EQ`, `cgmes:header:EQ`, `cgmes:schema:EQ` und so weiter. Die Beispiele laufen deshalb ohne Änderung auf Ihrem Modell. Enthält Ihr Dataset viele Netze oder viele Stunden, wählen Sie sie in der Adresse aus, zum Beispiel `http://localhost:8080/grid/sparql?scenarioTime=2022-06-16T23:30:00Z&mas=http://svedala.sd/CGMES`. Die Abfrage selbst bleibt gleich. Alle [Boundaries](./boundaries) zusammen stehen in `cgmes:boundary:EQ`, die gemeinsamen Daten in `cgmes:common:EQ`.

::: warning Boundary-Dateien mit dem älteren Header
cimnemom liest beide Arten von [Header](./model-header). Bei `dcat:Dataset` sagt ein Schlüsselwort, dass die Datei eine Boundary ist. Bei `md:FullModel` kann eine Boundary-Datei für CGMES 3.0 das Profil Core Equipment nennen, dasselbe wie ein Netz. Dann ist der Unterschied am Header nicht zu erkennen, und die Datei **wird zu einem Netz**. Also muss man es dem Server sagen: auf der Seite „Import and export“ im Feld „Content“ den Eintrag „boundary“ wählen oder mit dem Parameter `kind=boundary` importieren. Für gemeinsame Daten ist es „common data“ oder `kind=common`.
:::

Ein guter erster Test ist Svedala selbst. Laden Sie die [Originaldateien](https://github.com/entsoe/ReliCapGrid) und vergleichen Sie Ihre Ergebnisse mit denen auf diesen Seiten.

## Mit Fuseki {#with-fuseki}

Starten Sie ihn mit einem leeren Dataset im Arbeitsspeicher:

```sh
java -jar fuseki-server.jar --localhost --mem /grid
```

Die Adresse ist `http://localhost:3030/grid/sparql`. Auf zwei Dinge kommt es an:

- Fuseki liest RDF/XML, aber er kennt die besonderen Regeln von CIMXML nicht. Lesen Sie vor dem Laden [die Falle mit der Basisadresse](./identity#the-trap), sonst sind Ihre Leistungsschalter doppelt vorhanden.
- Die Graphnamen wählen Sie selbst. Laden Sie jede Datei in einen Graphen mit einem Namen aus diesem Buch, zum Beispiel `cgmes:model:EQ`. Dann finden die Beispiele Ihre Daten.

Am schnellsten geht es mit den Dateien dieses Buches. Das sind TriG-Dateien, die alle Graphnamen schon enthalten. Laden Sie <a href="./data/svedala.trig.txt" download="svedala.trig">svedala.trig</a> herunter und senden Sie die Datei an den Server:

```sh
curl -X POST -H "Content-Type: application/trig" --data-binary @svedala.trig http://localhost:3030/grid/data
```

In der PowerShell heißt es `curl.exe`.

## Verbinden {#connect}

1. Klicken Sie unter einem Beispiel auf **Eigenen Endpunkt verwenden** und geben Sie die Adresse ein. Sie gilt auf allen Seiten, bis Sie den Tab schließen.
2. Klicken Sie auf **Ausführen**.

Hier können Sie es probieren. Diese Abfrage zeigt alle Graphen eines Datasets und ist deshalb eine gute erste Frage:

<cim-example src="list-graphs.rq"></cim-example>

Weichen die Namen von denen in diesem Buch ab, ändern Sie sie in den Beispielen. Regeln haben unter dem Text ein eigenes Feld für die Graphen. Bevor eine Regel auf Ihren Daten läuft, sagt das Buch, wie groß die Graphen sind, denn der Browser muss sie laden.

Zurück zu Svedala geht es mit **Beispieldaten verwenden**.

## Wenn die Verbindung nicht klappt {#when-it-does-not-connect}

- **Safari** blockiert eine sichere Seite, die `http://localhost` aufruft. Verwenden Sie Chrome, Edge oder Firefox.
- **Chrome und Edge** fragen um Erlaubnis, Ihr lokales Netzwerk zu erreichen. Stimmen Sie für diese Seite zu.
- **Der Server muss diese Seite zulassen.** Die Regel heißt CORS. Fuseki lässt in der Grundeinstellung alle Seiten zu. cimnemom lässt dieses Buch zu, aber nur für Abfragen. Keine Webseite kann dort Ihre Daten ändern.

## Ältere Modelle {#older-models}

Die Beispiele verwenden CGMES 3.0. Modelle in CGMES 2.4.15 verwenden einen älteren Namensraum. Ändern Sie zuerst das Präfix:

```sparql
PREFIX cim: <http://iec.ch/TC57/2013/CIM-schema-cim16#>
```

Das genügt für Fragen zu Namen, Containern, Terminals, Schaltzuständen, Spannungen und Flüssen. Für alle Seiten genügt es nicht, denn nicht nur das Präfix ist anders:

| Thema | CGMES 2.4.15 | CGMES 3.0, wie in diesem Buch |
|---|---|---|
| [Grenzwerte](./numbers) | Ein Wert, `cim:CurrentLimit.value` in EQ | `normalValue` in EQ und `value` in SSH |
| [Boundary](./boundaries) | Die Profile EQBD und TPBD | Eine Datei, neue mit dem Profil EQ |
| [Profil im Header](./model-header) | Zum Beispiel `http://entsoe.eu/CIM/EquipmentCore/3/1` | Zum Beispiel `http://iec.ch/TC57/ns/CIM/CoreEquipment-EU/3.0` |
| Erweiterungen von ENTSO-E | Der Namensraum `http://entsoe.eu/CIM/SchemaExtension/3/1#` | `http://iec.ch/TC57/CIM100-European#` |
| In Betrieb | Nur als Ergebnis, in SV | `cim:Equipment.inService` in SSH und das Ergebnis in SV |
| [Identifikatoren](./identity) | Nicht immer eine UUID | Eine UUID |

Auch die Regeln in diesem Buch gehören zu CGMES 3.0. Zu älteren Modellen passen sie ohne Änderung nicht.
