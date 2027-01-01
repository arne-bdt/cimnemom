---
original: "eee661b24a7f"
---

# Vom einzelnen Netz zum Ganzen

Sie wissen jetzt, was in einem Modell steht. Nun schicken wir es auf die Reise.

Ein Leistungsschalter, Baujahr 1998, bleibt jahrzehntelang an seinem Platz. Sein Schaltzustand ändert sich irgendwann an einem Dienstag, und die Spannung daneben ist jede Sekunde eine andere. Niemand möchte das alles jedes Mal in einer einzigen Datei verschicken. Deshalb zerlegt CGMES ein Modell in **Profile**. Ein Profil ist eine vereinbarte Auswahl von Klassen und Eigenschaften für einen bestimmten Zweck.

| Kurzname | Profil | Welche Frage es beantwortet |
|---|---|---|
| EQ | Core Equipment (Betriebsmittel) | Was haben wir gebaut, und wie ist es verbunden? |
| SSH | Steady State Hypothesis (stationäre Annahmen) | Was nehmen wir für diesen Zeitpunkt an? Schaltzustände, Lasten, Erzeugung. |
| TP | Topology (Topologie) | Welche Teile sind elektrisch ein einziger Punkt? |
| SV | State Variables (Zustandsgrößen) | Was hat die Berechnung ergeben? Spannungen und Flüsse. |

Wo zwei Netze zusammentreffen, beschreibt ein kleines zusätzliches Modell die gemeinsamen Punkte. Das ist die [Boundary](./boundaries). Ältere Dateien verwenden dafür ein besonderes Profil, Equipment Boundary (EQBD). Neue Dateien verwenden EQ.

Es gibt noch mehr Profile: Short Circuit (SC) für den Kurzschluss, Operation (OP) für den Betrieb, Dynamics (DY) für die Dynamik und [zwei für Bilder](#a-drawing-and-a-map), Diagram Layout (DL) und Geographical Location (GL).

An den Betriebsmitteln ändert sich lange nichts. Für die nächste Stunde genügen deshalb neue Dateien für SSH, TP und SV.

<ProfileSheets />

## Eine Zeichnung und eine Karte {#a-drawing-and-a-map}

EQ weiß, dass ein Leistungsschalter mit einer Sammelschiene verbunden ist. Es weiß nicht, wo man ihn zeichnen soll. Das ergänzen zwei Profile:

- **DL** ist für Zeichnungen. Ein `cim:Diagram` enthält Diagrammobjekte. Jedes davon kann auf ein Objekt des Netzes verweisen, und seine Punkte haben auf der Zeichnung ein x und ein y. Ein Leistungsschalter kann auf vielen Zeichnungen stehen, jedes Mal an einer anderen Stelle.
- **GL** ist für Karten. Eine `cim:Location` gehört zu einem Objekt des Netzes, und ihre Punkte sind Koordinaten in der wirklichen Welt. Ein Umspannwerk braucht einen Punkt, eine Leitung kann eine lange Reihe davon haben. Die Location nennt auch ihr Koordinatensystem.

Bei DL geht es also darum, was gut lesbar ist, und bei GL darum, wo die Dinge sind. Eine Lastflussberechnung braucht weder das eine noch das andere, denn die Länge einer Leitung ist ein Wert in EQ. Die Dateien sind optional, und man kann sie getrennt austauschen. Vorsicht bei GL: Die genauen Standorte eines echten Netzes sind oft vertraulich.

Die Beispieldaten dieses Buches enthalten kein DL und kein GL. Die Zeichnungen auf diesen Seiten gehören zum Buch und nicht zu den Daten.

## Ein Etikett für jede Datei {#a-label-on-each-file}

Eine Datei muss sagen, was sie ist. Ihr **Header** nennt das Profil, den Zeitpunkt, den sie beschreibt, und die anderen Dateien, die sie braucht. Das sind die Header von Svedala:

<cim-example src="svedala-headers.rq"></cim-example>

Zwei Zeitangaben, und sie bedeuten nicht dasselbe. Das Modell beschreibt eine Nacht im Juni 2022. Die Dateien wurden im Februar 2025 geschrieben. Was dabei schiefgehen kann, zeigt die Seite über den [Modell-Header](./model-header).

## Vom einzelnen zum gemeinsamen Modell {#from-individual-to-common}

Jeder Betreiber sendet ein **Einzelnetzmodell** (individual grid model, IGM): sein eigenes Netz und für die Nachbarn nur einen einfachen Ersatz. Ein Koordinierungszentrum fügt alle zum **gemeinsamen Netzmodell** (common grid model, CGM) zusammen. Das geschieht jeden Tag aufs Neue, jeweils für den Folgetag und immer im selben Takt:

1. Jeder Betreiber bereitet seine Prognose vor: einen Zustand für jede Stunde und dazu eine einzige Betriebsmitteldatei, die für alle Stunden gilt.
2. Das Koordinierungszentrum sammelt die Modelle ein und prüft sie.
3. Es verbindet sie an den Grenzen. Wo die gemeinsamen Punkte liegen, sagt die [Boundary](./boundaries).
4. Es gleicht den Austausch zwischen den Netzen ab, damit alles zusammenpasst.
5. Es berechnet die Flüsse im gesamten Netz.
6. Es sendet das Ergebnis zurück: einen aktualisierten Zustand für jeden Betreiber und einen gemeinsamen Satz von Spannungen und Flüssen.

Dann beginnt die eigentliche Arbeit: Was passiert, wenn diese Leitung ausfällt?

Svedala bringt alles mit, was wir für diese Geschichte brauchen: den Nachbarn Belgovia, eine Boundary zwischen beiden und ein Koordinierungszentrum namens Jotunheim. Im [letzten Drittel](./boundaries) des Buches begleiten wir ein Modell durch diese Schritte.

## Das Wichtigste in Kürze {#what-you-need-to-remember}

- CIM liefert die Wörter, und CGMES sagt, wie man sie für einen Austausch verwendet.
- Dinge sind Objekte mit einer Klasse, Attributen und Assoziationen.
- Terminals und Knoten sagen, was verbunden ist.
- Ein Modell ist in Profile aufgeteilt, und jede Datei hat einen Header.

Das reicht, um echte Fragen zu stellen.

*Quellen: IEC 61970-600-1 und 600-2, mit den Vokabularen von CGMES 3.0 für DL und GL. ENTSO-E CGM Building Process Implementation Guide, Version 2.0.*

Weiter: [Alles ist ein Triple](./what-is-rdf)
