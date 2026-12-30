---
original: "f0fc145e98c6"
---

# Zwei Leute, ein Netz

Ada plant eine Instandhaltung in Hammarvattnet. Ben auch. Beide holen sich am Montagmorgen dasselbe Modell, und beide schicken am Freitag ein geändertes zurück. Welche der beiden Dateien nehmen Sie?

Wenn Sie die neuere nehmen, ist die Arbeit der anderen Person verloren, und niemand wird gewarnt.

Dagegen hilft es, den Stand vom Montag aufzubewahren. Mit drei Versionen sieht man, wer was geändert hat:

<cim-example src="who-changed-what.rq"></cim-example>

Ohne den alten Stand sieht man nur, dass sich die beiden Dateien unterscheiden. Hat Ada den Wert geändert, oder war es Ben? Das lässt sich dann nicht mehr sagen.

## Die Änderungen zusammenführen {#put-the-changes-together}

Das nennt man einen Drei-Wege-Merge. Das Rezept ist kurz: Behalten Sie, was niemand entfernt hat, und ergänzen Sie, was jemand hinzugefügt hat.

<cim-example src="merge-plans.rq"></cim-example>

Zuerst zur Last, `ST3_T1_LAST`: Ada und Ben hatten beide dieselbe Idee, nämlich 0,9 MW. Der Wert steht also nur einmal da, und es gibt keinen Konflikt.

Anders beim Generator, denn er hat zwei Werte. Ada möchte 2,5 MW und Ben 3,5 MW, und kein Computer kann wissen, wer recht hat. **Ein gutes Werkzeug hält hier an und fragt einen Menschen.** Ein schlechtes nimmt einen der beiden Werte und sagt nichts.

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

Das klappt, weil jede Eigenschaft hier nur einen Wert hat. Bei einer Eigenschaft mit mehreren Werten muss man die vollständigen Mengen vergleichen. Die Abfrage übersieht auch noch einen weiteren Konflikt: Ada ändert einen Wert, und Ben löscht ihn. Dann gibt es kein `?ben` zum Vergleichen.
:::

## Kein Konflikt, und trotzdem dunkel {#no-conflict-and-still-dark}

Sehen Sie sich das zusammengeführte Ergebnis noch einmal an, und dazu das Umspannwerk:

<HammarvattnetDiagram />

Ada hat den Leistungsschalter der ersten Leitung geöffnet, `FS50-ST3_L1-S`. Ben hat den der zweiten geöffnet, `FS50-ST3_L2-S`. Sie haben verschiedene Objekte geändert, also gibt es überhaupt keinen Konflikt.

Und Hammarvattnet ist vom Netz getrennt. Sein kleiner Generator steht jetzt mit einer einzigen Last allein da.

Ein Merge vergleicht Aussagen. Er weiß nicht, was ein Netz ist. Deshalb gilt dasselbe wie bei [Differenzmodellen](./differences): Prüfen Sie das *Ergebnis*, also das zusammengeführte Modell, erst mit Ihren [Regeln](./validity) und dann mit einer Lastflussberechnung. Zwei richtige Pläne können zusammen einen falschen ergeben.

## Jeden Tag aufs Neue {#do-it-every-day}

Die Pflege von Netzmodellen (network model management) besteht zum größten Teil aus genau dieser Arbeit, jahrelang und mit vielen Beteiligten. Einige Gewohnheiten machen sie erträglich:

- Geben Sie jeder Person und jedem Projekt eine private Kopie zum Arbeiten. In der Softwareentwicklung heißt das **Branch**.
- Überschreiben Sie nie eine Version. Legen Sie eine neue an, und schreiben Sie dazu, wer sie wann und warum erstellt hat.
- Geben Sie jeder Version, die das Haus verlässt, einen Namen. Fragt nächstes Jahr jemand danach, können Sie sie noch öffnen.
- Führen Sie früh zusammen. Konflikte wachsen mit der Zeit.

[cimnemom](./own-data#with-cimnemom), der Server zu diesem Buch, macht das alles für CIM-Modelle. Die Abfragen auf dieser Seite zeigen die Idee dahinter.

*Quelle: ENTSO-E CIM-based Network Model Management Implementation Guide, Version 1.0, zu Versionen und Änderungssätzen (change sets). Ada, Ben und ihre Pläne sind erfunden. Sie gehören nicht zu den Daten von ENTSO-E.*

Weiter: [Leistungsschalter prüfen](./validate-the-breakers)
