---
original: "f0fc145e98c6"
---

# Twee mensen, één net

Ada plant onderhoud in Hammarvattnet. Ben ook. Op maandagochtend pakken ze allebei hetzelfde model, en op vrijdag sturen ze allebei een gewijzigde versie terug. Welk bestand neem je?

Neem je het nieuwste, dan is het werk van de ander weg. En niemand krijgt een waarschuwing.

De remedie: bewaar de toestand van maandag. Met drie versies zie je precies wie wat heeft gedaan:

<cim-example src="who-changed-what.rq"></cim-example>

Zonder de oude toestand zie je alleen dat de twee bestanden verschillen. Heeft Ada die waarde veranderd, of was het Ben? Dat is niet meer te zien.

## Voeg de wijzigingen samen {#put-the-changes-together}

Dit heet een drieweg-merge (three-way merge). Het recept is kort: bewaar wat niemand heeft verwijderd, en neem over wat iemand heeft toegevoegd.

<cim-example src="merge-plans.rq"></cim-example>

Kijk naar de belasting, `ST3_T1_LAST`. Ada en Ben hadden hier hetzelfde idee, 0,9 MW, dus staat die waarde er maar één keer. Dat is geen conflict.

Kijk nu naar de generator. Die heeft twee waarden. Ada wil 2,5 MW en Ben wil 3,5 MW, en geen computer kan weten wie er gelijk heeft. **Een goede tool stopt hier en vraagt het aan een mens.** Een slechte tool kiest er stilletjes een uit.

::: tip Probeer het zelf
Verander de eerste query zo dat je alleen de conflicten ziet: hetzelfde object en dezelfde eigenschap, door beiden gewijzigd, maar met een verschillend resultaat. Je hebt de oude toestand en beide plannen in één patroon nodig.
:::

::: details Toon een oplossing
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

Dit werkt omdat elke eigenschap hier één waarde heeft. Bij een eigenschap met meerdere waarden moet je de volledige verzamelingen vergelijken. De query mist ook nog een soort conflict: Ada verandert een waarde en Ben gooit die juist weg. Dan is er geen `?ben` om mee te vergelijken.
:::

## Geen conflict, en toch donker {#no-conflict-and-still-dark}

Kijk nog eens naar het samengevoegde resultaat, en naar het station:

<HammarvattnetDiagram />

Ada heeft de vermogensschakelaar van de eerste lijn geopend, `FS50-ST3_L1-S`. Ben heeft de vermogensschakelaar van de tweede geopend, `FS50-ST3_L2-S`. Ze hebben verschillende objecten gewijzigd, dus er is helemaal geen conflict.

En toch is Hammarvattnet nu van het net afgesneden. De kleine generator staat er alleen voor, met één belasting.

Een merge vergelijkt triples en weet niet wat een net is. Daarom geldt hier dezelfde regel als voor [verschilmodellen](./differences): controleer het *resultaat*. Laat eerst je [regels](./validity) en dan een loadflow op het samengevoegde model los. Twee correcte plannen kunnen samen een fout plan opleveren.

## En dat elke dag weer {#do-it-every-day}

Het beheer van netmodellen (network model management) komt grotendeels hierop neer, maar dan jarenlang en met veel mensen. Met een paar goede gewoonten blijft het te doen:

- Geef elke persoon of elk project een eigen kopie om in te werken. Softwareontwikkelaars noemen dat een **branch**.
- Overschrijf nooit een versie. Voeg een nieuwe toe en schrijf op wie, wanneer en waarom.
- Geef elke versie die de deur uit gaat een naam. Vraagt iemand er volgend jaar naar, dan kun je die nog openen.
- Wacht niet te lang met samenvoegen. Hoe langer je wacht, hoe meer conflicten je krijgt.

[cimnemom](./own-data#with-cimnemom), de server die bij dit boek hoort, regelt dit voor CIM-modellen. De query's op deze pagina laten het idee erachter zien.

*Bron: ENTSO-E CIM-based Network Model Management Implementation Guide, versie 1.0, over versies en wijzigingssets. Ada, Ben en hun plannen zijn verzonnen. Ze horen niet bij de data van ENTSO-E.*

Volgende: [Controleer de vermogensschakelaars](./validate-the-breakers)
