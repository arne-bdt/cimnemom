---
original: "53850902bcb4"
---

# Abkürzungen

Die Abkürzungen aus diesem Buch und den Dokumenten von ENTSO-E, jeweils mit der Seite, auf der sie erklärt werden.

## Profile {#profiles}

| Kurz | Lang | Seite |
|---|---|---|
| DL | Diagram Layout (Diagrammlayout) | [Eine Zeichnung und eine Karte](./exchange#a-drawing-and-a-map) |
| DY | Dynamics (Dynamik) | [Nicht in diesem Buch](./not-covered) |
| EQ | Core Equipment (Betriebsmittel) | [Vom einzelnen Netz zum Ganzen](./exchange) |
| EQBD | Equipment Boundary (Betriebsmittel an der Netzgrenze) | [Netzgrenzen](./boundaries#how-do-you-recognise-a-boundary) |
| GL | Geographical Location (geografische Lage) | [Eine Zeichnung und eine Karte](./exchange#a-drawing-and-a-map) |
| OP | Operation (Betrieb) | [Nicht in diesem Buch](./not-covered) |
| SC | Short Circuit (Kurzschluss) | [Nicht in diesem Buch](./not-covered) |
| SSH | Steady State Hypothesis (stationäre Annahmen) | [Vom einzelnen Netz zum Ganzen](./exchange) |
| SV | State Variables (Zustandsgrößen) | [Ergebnisse der Lastflussberechnung](./power-flow) |
| TP | Topology (Topologie) | [Topologie](./topology) |
| TPBD | Topology Boundary (Topologie an der Netzgrenze), nur vor CGMES 3.0 | [Netzgrenzen](./boundaries#how-do-you-recognise-a-boundary) |

## Stromnetze {#power-systems}

| Kurz | Lang | Bedeutung |
|---|---|---|
| CGM | Common grid model (gemeinsames Netzmodell) | Die Netze vieler Betreiber [zusammen](./exchange#from-individual-to-common) |
| DSO | Distribution system operator (Verteilernetzbetreiber, VNB) | Er betreibt ein regionales oder lokales Netz. |
| HVDC | High-voltage direct current (Hochspannungs-Gleichstrom-Übertragung, HGÜ) | Eine Leitung für Gleichstrom mit einem Konverter an jedem Ende |
| IGM | Individual grid model (Einzelnetzmodell) | Das Modell [eines Betreibers](./exchange#from-individual-to-common) |
| MAS | Modelling authority set | Der Teil eines Modells, für den [eine Modellierungsstelle](./model-header) verantwortlich ist |
| N-1 | Alle Elemente bis auf eines | [Was, wenn eine Leitung ausfällt?](./power-flow#what-if-a-line-fails) |
| PATL | Permanent admissible transmission loading (dauerhafte Strombelastbarkeit) | Der [Grenzwert](./numbers#is-the-line-overloaded), der auf Dauer gilt |
| RCC | Regional coordination centre (regionales Koordinierungszentrum) | Es führt die Modelle seiner Region zusammen. |
| TATL | Temporarily admissible transmission loading (temporäre Strombelastbarkeit) | Ein [Grenzwert](./numbers#is-the-line-overloaded) für einige Minuten |
| TSO | Transmission system operator (Übertragungsnetzbetreiber, ÜNB) | Er betreibt das Übertragungsnetz eines Landes oder eines Teils davon. |

## Normen und Daten {#standards-and-data}

| Kurz | Lang | Bedeutung |
|---|---|---|
| CGMES | Common Grid Model Exchange Standard | [Die Regeln für den Austausch](./why-cim#what-cgmes-is) |
| CIM | Common Information Model | [Die Wörter für ein Stromnetz](./why-cim#what-cim-is) |
| CIMXML | CIM als XML | [Das Dateiformat](./identity#the-mrid) |
| ENTSO-E | European Network of Transmission System Operators for Electricity (Verband Europäischer Übertragungsnetzbetreiber) | Er veröffentlicht die Profile und die Testdaten dieses Buches. |
| IEC | International Electrotechnical Commission (Internationale Elektrotechnische Kommission) | Sie pflegt CIM. |
| IRI | Internationalized Resource Identifier | [Die Adresse eines Dings](./what-is-rdf#things-and-values) in RDF |
| mRID | Master resource identifier | [Der Identifikator eines Objekts](./identity#the-mrid) |
| NC | Network code (Netzkodex) | Eine europäische Verordnung. Die Profile der Network Codes stehen [nicht in diesem Buch](./not-covered). |
| RDF | Resource Description Framework | [Fakten als Triples](./what-is-rdf) |
| RDFS | RDF Schema | Die Sprache der [Wörterbücher](./dictionary) |
| DX-PROF | Profiles Vocabulary des W3C, aus dessen Gruppe für den Austausch von Datasets (DX) | [Was heißt hier „gültig“?](./validity#who-tells-you-which-graphs) |
| SHACL | Shapes Constraint Language | [Regeln für Daten](./validate-the-breakers) |
| SPARQL | SPARQL Protocol and RDF Query Language | [Fragen an Daten](./find-the-breakers). Das S steht wirklich für „SPARQL“ selbst. |
| UUID | Universally unique identifier | Die lange Zufallszahl in einer mRID |

Fehlt ein Wort? Vielleicht ist es der Name einer Klasse oder einer Eigenschaft. Dann hilft das [Wörterbuch](./dictionary).

*Quellen: die Vokabulare von CGMES 3.0 für die Profile und Grenzwerte; die Seiten in den Tabellen für alle anderen Wörter.*
