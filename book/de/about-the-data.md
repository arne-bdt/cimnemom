---
original: "764263ac9b1a"
---

# Über die Daten

## Svedala und seine Nachbarn {#svedala-and-its-neighbours}

Die Netzmodelle in diesem Buch stammen aus **ReliCapGrid**, einer Sammlung synthetischer Testmodelle. „Synthetisch“ heißt, dass niemand mit ihrer Hilfe ein echtes Umspannwerk finden kann.

> ReliCapGrid (Reliability Capacity Grid), © ENTSO-E, [github.com/entsoe/ReliCapGrid](https://github.com/entsoe/ReliCapGrid), Lizenz [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). Teile dieses Werks beruhen auf dem Svedala-Modell von [Svenska kraftnät](https://www.svk.se/), veröffentlicht unter CC BY-SA 4.0.

ENTSO-E hat dieses Buch weder geprüft noch gebilligt.

| Name in den Beispielen | Inhalt | Geändert? |
|---|---|---|
| `svedala` | Das vollständige Modell: Betriebsmittel, Zustand, Topologie, Ergebnisse, gemeinsame Daten und zwei Boundaries | Nur das Format |
| `belgovia` | Der Nachbar, ohne seine Boundaries zu anderen Netzen | Nur das Format |
| `jotunheim` | Der aktualisierte Zustand von Svedala aus dem Koordinierungszentrum | Das Format. Die beiden Listen mit der Differenz haben wir berechnet. |
| `storfors` | Ein Umspannwerk von Svedala | Ein kleiner Teil, aber nichts hinzugefügt |
| `broken` | Das Umspannwerk Hammarvattnet | **Wir haben Fehler eingebaut** |
| `plans` | Das Umspannwerk Hammarvattnet mit den Plänen von Ada und Ben | **Die Pläne haben wir erfunden** |
| `no-base`, `no-types` | Kleine Teile, so wie ein Werkzeug sie liest, das CGMES nicht kennt | **Wir haben Identifikatoren und Datentypen geändert** |

„Nur das Format“ heißt: Wir haben CIMXML in TriG umgewandelt, jedem Wert seinen Datentyp gegeben und jedes Modell auf zwei [Graphen](./what-is-rdf#folders-for-triples) verteilt, einen für den Header und einen für den Inhalt. Die Dateien haben dieselbe Lizenz wie das Original.

## Die Wörterbücher {#the-dictionaries}

Unter dem Namen `schema` stehen in den Beispielen die Vokabulare von CGMES 3.0, unter `profiles` die [Beschreibungen seiner Profile](./validity#who-tells-you-which-graphs). Beide stammen aus der [ENTSO-E Application Profiles Library](https://github.com/entsoe/CGMES-AP), Copyright 2025 The Apache Software Foundation, Lizenz [Apache 2.0](https://www.apache.org/licenses/LICENSE-2.0). Geändert haben wir nur das Format.

## Selbst machen {#do-it-yourself}

Ein [Skript](https://github.com/arne-bdt/cimnemom/blob/main/book/tools/book_data.py) erzeugt alle Dateien aus den Originalen. Die vollständigen Lizenzhinweise stehen in <a href="./data/LICENSE.txt" target="_self">LICENSE.txt</a>.

Sie können auch die CIMXML-Dateien des Originals herunterladen und auf [Ihrem eigenen Server](./own-data) verwenden.
