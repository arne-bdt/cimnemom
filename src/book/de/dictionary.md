---
original: "8cd92b64f690"
---

# Im Wörterbuch nachschlagen

Was bedeutet `cim:ACLineSegment.bch`? Sie können im Web danach suchen, oder Sie fragen einfach die Daten.

CGMES veröffentlicht für jedes Profil ein Vokabular. Das ist ein Wörterbuch in RDF: Jede Klasse und jede Eigenschaft hat einen Eintrag mit einer Beschreibung. In diesem Buch stehen die Wörterbücher in den Graphen `cgmes:schema:EQ`, `cgmes:schema:SSH` und so weiter.

<cim-example src="dictionary.rq"></cim-example>

`bch` ist also der kapazitive Blindleitwert (Ladesuszeptanz) der Leitung. Der Text stammt von den Autoren des Standards. Da kann keine Seite dieses Buches mithalten. Sehen Sie deshalb am besten immer zuerst hier nach.

::: tip Zum Ausprobieren
Ändern Sie `cim:ACLineSegment` in `cim:Conductor`. Von dort erbt eine Leitung ihre Länge.
:::

## Werte und ihre Einheiten {#values-and-their-units}

In den Daten steht bei der Leitung CL13 `x = 16`. Sechzehn was? Das Wörterbuch kennt den Typ jeder Eigenschaft, und der Typ hat eine Einheit. Verknüpfen wir das Modell mit seinem Wörterbuch:

<cim-example src="dictionary-values.rq"></cim-example>

Aus dem Vorsatz `k` und der Einheit `m` werden Kilometer. Bei der letzten Zeile sollten Sie stutzen: Die Leitung CL13 ist 0,01 km lang. Zehn Meter, für eine Leitung zwischen zwei Umspannwerken? Darauf [kommen wir zurück](./validity#step-3-can-this-be-true).

## Dasselbe Wort in zwei Wörterbüchern {#the-same-word-in-two-dictionaries}

Wo kann in einem Modell stehen, dass etwas offen ist?

<cim-example src="dictionary-profiles.rq"></cim-example>

In zwei Profilen, und zwar mit zwei Bedeutungen. Das eine Mal geht der Wert in eine Berechnung ein, das andere Mal ist er ihr Ergebnis. Was eine Aussage bedeutet, hängt also auch davon ab, aus welchem Profil sie stammt.

::: tip Zum Ausprobieren
Ändern Sie `"open"@en` in `"p"@en`. Wie viele verschiedene Dinge in CGMES haben ein `p`? Das `@en` ist eine Sprachangabe: Der Text ist Englisch.
:::

*Quelle: die Vokabulare von CGMES 3.0 in der ENTSO-E Application Profiles Library.*

Weiter: [Ein Netz, viele Profile](./profiles)
