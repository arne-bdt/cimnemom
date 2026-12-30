---
original: "64d57062825c"
---

# Das SPARQL-Kochbuch

Kurze Rezepte zum Kopieren, Ändern und Mitnehmen. Jedes läuft hier auf [Svedala](./meet-svedala), wenn im Text nichts anderes steht.

**Bevor Sie ein Rezept auf eigene Daten anwenden:** Vergleichen Sie die Namen der Graphen. [Diese Abfrage](./profiles) zeigt, was vorhanden ist. Wenn Ihr Server alles im Standardgraphen ablegt, entfernen Sie die Teile mit `GRAPH` und `FROM`.

## Was steht in diesem Modell? {#what-is-in-this-model}

Die erste Abfrage für jeden unbekannten Datenbestand. Interessant sind Klassen, die man nicht erwartet hat, und Klassen, die fehlen.

<cim-example src="svedala-classes.rq"></cim-example>

## Alles über ein Objekt {#everything-about-one-object}

Mit dem Graphen, damit man sieht, welches Profil was sagt.

<cim-example src="recipe-one-object.rq"></cim-example>

## Wer verweist auf dieses Objekt? {#who-points-to-this-object}

Dieselbe Frage von der anderen Seite. In CIM steckt das halbe Wissen über ein Objekt in den Objekten, die darauf verweisen.

<cim-example src="recipe-who-refers.rq"></cim-example>

## Alle Betriebsmittel eines Umspannwerks {#all-equipment-of-a-substation}

Betriebsmittel liegen in einer Spannungsebene oder direkt im Umspannwerk, wie es bei Transformatoren oft der Fall ist. `UNION` sammelt beides ein. Hat Ihr Modell auch Schaltfelder (`cim:Bay`), kommt ein drittes Muster dafür hinzu.

<cim-example src="recipe-equipment-per-substation.rq"></cim-example>

## Wohin führen die Leitungen eines Umspannwerks? {#where-do-the-lines-of-a-substation-go}

Vom Umspannwerk zu seinen Knoten, jede Leitung entlang und dann ein Blick auf das andere Ende. Die Kuppelleitung `TieLine_SD-EH2` hat dort kein Umspannwerk, weil sie an einem Grenzpunkt endet.

<cim-example src="recipe-line-ends.rq"></cim-example>

## Welche Werte fehlen? {#which-values-are-missing}

Hier: Leistungsschalter ohne Normalstellung. Mit einer anderen Klasse und einer anderen Eigenschaft findet man andere Lücken. Dieses Rezept und das nächste verwenden das beschädigte Modell aus [Was heißt hier „gültig“?](./validity)

<cim-example src="recipe-missing-value.rq"></cim-example>

## Welche Verweise führen ins Leere? {#which-references-lead-nowhere}

Alle Verweise auf Objekte, die in diesem Graphen keine Klasse haben. Geht es um einen Verweis in ein anderes Profil, ergänzt man dessen Graphen mit `FROM`.

<cim-example src="recipe-lost-references.rq"></cim-example>

## Ist die Bilanz an jedem Knoten ausgeglichen? {#does-each-bus-balance}

Was hineinfließt, muss auch hinausfließen. Diese Abfrage zeigt nur Knoten mit mehr als 1 MW zu viel oder zu wenig.

<cim-example src="recipe-bus-balance.rq"></cim-example>

Zwei Knoten und dieselbe Zahl mit entgegengesetzten Vorzeichen. Die 203 MW fließen vom einen zum anderen. Die Verbindung ist der beibehaltene Leistungsschalter aus [Ein Gang durch das Netz](./topology#check-the-topology-processor). Leistungsschalter stehen nicht in der Liste der Klassen, deshalb zählt die Abfrage ihren Fluss nicht mit.

## Welche Leitungen verlieren am meisten? {#which-lines-lose-the-most}

Man addiert die Flüsse an beiden Enden einer Leitung. Was übrig bleibt, wird dort zu Wärme.

<cim-example src="recipe-losses.rq"></cim-example>

## Weitere Rezepte in den Kapiteln {#more-recipes-in-the-chapters}

| Frage | Seite |
|---|---|
| Welche Leistungsschalter hat ein Umspannwerk? | [Leistungsschalter finden](./find-the-breakers) |
| Wie finde ich alle Unterklassen einer Klasse? | [Klassen und Vererbung](./classes) |
| Was bedeutet diese Eigenschaft, und welche Einheit hat sie? | [Im Wörterbuch nachschlagen](./dictionary) |
| Welches Profil steht in welchem Graphen? | [Ein Netz, viele Profile](./profiles) |
| Welche Modelle braucht dieses Ergebnis? | [Der Modell-Header](./model-header) |
| Welche Schalter sind nicht in ihrer Normalstellung? | [Ist der Schalter offen?](./switch-state) |
| Was ist mit diesem Knoten verbunden? | [Terminals und Knoten](./terminals) |
| Was kann ich von diesem Knoten aus erreichen? | [Ein Gang durch das Netz](./topology) |
| Welche Grenzwerte sind verletzt? | [Zahlen, die lügen](./numbers) |
| Welche Knoten haben keine Spannung, und wie voll ist eine Leitung? | [Das Ergebnis einer Lastflussberechnung lesen](./power-flow) |
| Wer hat an der Grenze eine Leitung? | [Die Grenze zwischen zwei Netzen](./boundaries#does-everybody-show-up) |
| Sind sich die Nachbarn einig? | [Mehrere Netze zusammenführen](./assembly) |
| Was ändert ein Differenzmodell? | [Nur die Änderungen senden](./differences) |

## Wenn eine Abfrage nichts liefert {#when-a-query-returns-nothing}

SPARQL warnt nicht. Diese Liste hilft:

1. Ist jeder Name einer Eigenschaft richtig? `cim:Switch.opne` ist erlaubt und passt auf nichts.
2. Ist der Namensraum richtig? `http://iec.ch/TC57/CIM100#` gehört zu CGMES 3.0. Ältere Modelle verwenden einen anderen.
3. Sucht die Abfrage im richtigen [Graphen](./profiles)? Ohne `GRAPH` oder `FROM` sieht sie nur den Standardgraphen.
4. Fragt sie nach einer Oberklasse, während die Daten die [Unterklasse](./classes) nennen?
5. Haben beide Seiten des Joins dieselben [Identifikatoren](./identity)?
6. Wird [Text mit einer Zahl](./numbers) verglichen?
7. Fehlt ein Wert in den Daten, und fehlt in der Abfrage das `OPTIONAL`?

Entfernen Sie eine Zeile nach der anderen, bis Zeilen erscheinen. Die zuletzt entfernte Zeile ist die schuldige.
