---
original: "2fa01e6143da"
---

# Was nicht in diesem Buch steht

Dieses Buch erklärt, wie man ein Netzmodell für eine Lastflussberechnung liest, befragt und prüft. CIM und CGMES können mehr. Hier steht, was wir weggelassen haben und wo man es findet.

## Teile von CGMES {#parts-of-cgmes}

| Thema | Worum es geht | Wo man es findet |
|---|---|---|
| Kurzschluss (SC) | Weitere Werte für dieselben Betriebsmittel, zum Beispiel der Widerstand einer Leitung im Nullsystem | Das Wörterbuch `cgmes:schema:SC` ist in diesem Buch enthalten, Sie können also [darin nachschlagen](./dictionary). Die Daten von Svedala enthalten keine solchen Werte. |
| Dynamik (DY) | Wie sich Maschinen und Regler in den Sekunden nach einem Netzfehler verhalten | [Anwendungsprofile für CGMES 3.0](https://github.com/entsoe/CGMES-AP) |
| Betrieb (OP) | Messungen und ihre Verbindung zu den Betriebsmitteln | Das Wörterbuch `cgmes:schema:OP` ist in diesem Buch enthalten, Daten dazu aber nicht |
| Gleichstrom | Konverter und Leitungen für Gleichstrom. Ihre Klassen stehen in EQ, ihre Sollwerte in SSH. | Die Wörterbücher. Svedala hat nur Wechselstrom. |
| Zeichnungen und Karten (DL, GL) | Wir [sagen nur, was sie sind](./exchange#a-drawing-and-a-map). | Dieselben Anwendungsprofile |
| Austausch eines Netzgebiets | `cim:ControlArea` und `cim:TieFlow` sagen, wie viel Leistung ein Gebiet importieren oder exportieren muss. | Das Wörterbuch. Lesen Sie aber zuerst die Warnung unten. |

::: warning Das Vorzeichen des Nettoaustauschs
Laut Vokabular ist ein positiver Wert von `cim:ControlArea.netInterchange` ein Import. Laut dem ENTSO-E-Leitfaden für das gemeinsame Netzmodell ist eine positive Nettoposition ein Export. Die Daten von Svedala folgen dem Vokabular: Svedala exportiert 623 MW und hat den Wert −622,5. Stimmen Sie sich mit Ihrem Partner ab, bevor Sie diesen Wert verwenden.
:::

## Rund um CGMES {#around-cgmes}

- **Prozesse der Network Codes.** Ausfälle, Entlastungsmaßnahmen, Fahrpläne und die Verfügbarkeit von Betriebsmitteln haben eigene Profile, die [Network-Code-Profile](https://github.com/entsoe/NC-AP). Auf die Objekte in EQ verweisen sie mit deren [Identifikatoren](./identity). Wir verwenden nur die Klassen für [Grenzpunkte](./boundaries).
- **Niederspannung und einzelne Phasen.** CGMES beschreibt Netze mit drei symmetrischen Phasen. Für Verteilernetze hat CIM weitere Klassen, in der Reihe IEC 61968.
- **Strommärkte.** Darum geht es in der Reihe IEC 62325.
- **Ältere Modelle.** Die Seite über das eigene Netz nennt die [Unterschiede zu CGMES 2.4.15](./own-data#older-models).

## Worum es in diesem Buch gar nicht geht {#not-a-subject-of-this-book-at-all}

- **Die Mathematik einer Lastflussberechnung.** Wir [lesen nur ihr Ergebnis](./power-flow).
- **Ein Test Ihrer Software.** Dafür hat ENTSO-E ein Verfahren, die [Konformitätsprüfung](https://www.entsoe.eu/data/cim/cim-conformity-and-interoperability/).
- **Die Regeln, die Sie einhalten müssen.** Wir nennen einige Dokumente, aber es gilt immer nur die jeweils aktuelle Version. Die meisten stehen in der [CGMES-Bibliothek](https://www.entsoe.eu/data/cim/cim-for-grid-models-exchange/) von ENTSO-E.

*Quellen: die Vokabulare von CGMES 3.0; ENTSO-E CGM Building Process Implementation Guide, Version 2.0, zur Nettoposition; die verlinkten Seiten von ENTSO-E.*
