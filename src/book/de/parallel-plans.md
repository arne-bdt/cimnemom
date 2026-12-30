---
original: "68145c68ea13"
---

# Zwei Personen, ein Netz

Ada plant eine Instandhaltung in Hammarvattnet. Ben auch. Beide nehmen am Montagmorgen dasselbe Modell, und beide senden am Freitag ein geändertes zurück. Welche Datei nimmt man?

Nimmt man die neuere, verschwindet die Arbeit der anderen Person. Niemand wird gewarnt.

Das Mittel dagegen: den Zustand vom Montag aufheben. Mit drei Versionen sieht man, wer was getan hat:

<cim-example src="who-changed-what.rq"></cim-example>

Ohne den alten Zustand sieht man nur, dass die beiden Dateien verschieden sind. Eine Änderung von Ada lässt sich dann nicht von einer Änderung unterscheiden, die Ben *nicht* gemacht hat.

## Die Änderungen zusammenführen {#put-the-changes-together}

Das heißt Drei-Wege-Merge. Das Rezept hat zwei Teile: behalten, was niemand entfernt hat, und hinzufügen, was jemand hinzugefügt hat.

<cim-example src="merge-plans.rq"></cim-example>

Ein Blick auf die Last, `ST3_T1_LAST`: Ada und Ben hatten dieselbe Idee, 0,9 MW, also steht sie einmal da. Das ist kein Konflikt.

Nun zum Generator. Er hat zwei Werte. Ada möchte 2,5 MW und Ben 3,5 MW, und kein Computer kann wissen, wer recht hat. **Ein gutes Werkzeug hält hier an und fragt einen Menschen.** Ein schlechtes nimmt einen der beiden Werte und sagt nichts.

::: tip Zum Ausprobieren
Ändern Sie die erste Abfrage so, dass sie nur die Konflikte zeigt: dasselbe Objekt und dieselbe Eigenschaft, von beiden geändert, mit verschiedenen Ergebnissen. Dafür müssen der alte Zustand und beide Pläne in einem Muster stehen.
:::

::: details Eine Lösung anzeigen
```sparql
PREFIX cgmes: <cgmes:>
PREFIX cim: <http://iec.ch/TC57/CIM100#>

SELECT ?name ?property ?ada ?ben
WHERE {
  GRAPH cgmes:model:SSH { ?object ?property ?before }
  GRAPH cgmes:model:SSH:Ada { ?object ?property ?ada }
  GRAPH cgmes:model:SSH:Ben { ?object ?property ?ben }
  FILTER (?ada != ?before && ?ben != ?before && ?ada != ?ben)
  GRAPH cgmes:model:EQ { ?object cim:IdentifiedObject.name ?name }
}
```

Das klappt, weil jede Eigenschaft hier einen Wert hat. Bei einer Eigenschaft mit mehreren Werten muss man die vollständigen Mengen vergleichen. Die Abfrage übersieht auch noch einen weiteren Konflikt: Ada ändert einen Wert, und Ben löscht ihn. Dann gibt es kein `?ben` zum Vergleichen.
:::

## Kein Konflikt, und trotzdem dunkel {#no-conflict-and-still-dark}

Sehen Sie sich das zusammengeführte Ergebnis noch einmal an, und dazu die Station:

<HammarvattnetDiagram />

Ada hat den Leistungsschalter der ersten Leitung geöffnet, `FS50-ST3_L1-S`. Ben hat den der zweiten geöffnet, `FS50-ST3_L2-S`. Sie haben verschiedene Objekte geändert, also gibt es überhaupt keinen Konflikt.

Und Hammarvattnet ist vom Netz getrennt. Sein kleiner Generator steht jetzt mit einer einzigen Last allein da.

Ein Merge vergleicht Aussagen. Er weiß nicht, was ein Netz ist. Deshalb gilt dieselbe Regel wie bei [Differenzmodellen](./differences): Geprüft wird das *Ergebnis*. Auf das zusammengeführte Modell wendet man die [Regeln](./validity) an und danach eine Lastflussberechnung. Zwei richtige Pläne können zusammen einen falschen ergeben.

## Jeden Tag aufs Neue {#do-it-every-day}

Die Pflege von Netzmodellen (network model management) ist zum größten Teil genau das, jahrelang wiederholt und mit vielen Menschen. Einige Gewohnheiten machen es erträglich:

- Jede Person und jedes Projekt bekommt eine private Kopie zum Arbeiten. In der Softwareentwicklung heißt das **Branch**.
- Eine Version wird nie überschrieben. Man fügt eine neue hinzu und schreibt auf, wer, wann und warum.
- Jede Version, die das Haus verlassen hat, bekommt einen Namen. Fragt nächstes Jahr jemand danach, lässt sie sich noch öffnen.
- Früh zusammenführen. Konflikte wachsen mit der Zeit.

[cimnemom](./own-data#with-cimnemom), der Server zu diesem Buch, macht das alles für CIM-Modelle. Die Abfragen auf dieser Seite zeigen die Idee dahinter.

*Quelle: ENTSO-E CIM-based Network Model Management Implementation Guide, Version 1.0, zu Versionen und Änderungssätzen (change sets). Ada, Ben und ihre Pläne sind erfunden. Sie gehören nicht zu den Daten von ENTSO-E.*

Weiter: [Leistungsschalter prüfen](./validate-the-breakers)
