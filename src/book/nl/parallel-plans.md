---
original: "68145c68ea13"
---

# Twee mensen, één net

Ada plant onderhoud in Hammarvattnet. Ben ook. Allebei nemen ze op maandagochtend hetzelfde model, en allebei sturen ze op vrijdag een gewijzigd model terug. Welk bestand neem je?

Neem je het nieuwste, dan verdwijnt het werk van de ander. Niemand krijgt een waarschuwing.

De oplossing is: bewaar de toestand van maandag. Met drie versies kun je zien wie wat heeft gedaan:

<cim-example src="who-changed-what.rq"></cim-example>

Zonder de oude toestand zie je alleen dat de twee bestanden verschillen. Je kunt een wijziging van Ada niet onderscheiden van een wijziging die Ben *niet* heeft gemaakt.

## Voeg de wijzigingen samen {#put-the-changes-together}

Dit heet een drieweg-merge (three-way merge). Het recept heeft twee delen: houd wat niemand heeft verwijderd, en voeg toe wat iemand heeft toegevoegd.

<cim-example src="merge-plans.rq"></cim-example>

Kijk naar de belasting, `ST3_T1_LAST`. Ada en Ben hadden hetzelfde idee, 0,9 MW, dus staat die er één keer. Dat is geen conflict.

Kijk nu naar de generator. Die heeft twee waarden. Ada wil 2,5 MW en Ben wil 3,5 MW, en geen computer kan weten wie er gelijk heeft. **Een goede tool stopt hier en vraagt het aan een mens.** Een slechte tool neemt een van de twee en zegt niets.

::: tip Probeer het zelf
Verander de eerste query zo dat ze alleen de conflicten toont: hetzelfde object en dezelfde eigenschap, door beiden gewijzigd, met een verschillend resultaat. Je hebt de oude toestand en beide plannen in één patroon nodig.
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

Dit werkt omdat elke eigenschap hier één waarde heeft. Bij een eigenschap met meerdere waarden moet je de volledige verzamelingen vergelijken. De query mist ook nog een soort conflict: Ada verandert een waarde, en Ben verwijdert haar. Dan is er geen `?ben` om mee te vergelijken.
:::

## Geen conflict, en toch donker {#no-conflict-and-still-dark}

Kijk nog eens naar het samengevoegde resultaat, en naar het station:

<HammarvattnetDiagram />

Ada heeft de vermogensschakelaar van de eerste lijn geopend, `FS50-ST3_L1-S`. Ben heeft de vermogensschakelaar van de tweede geopend, `FS50-ST3_L2-S`. Ze hebben verschillende objecten gewijzigd, dus er is helemaal geen conflict.

En Hammarvattnet is van het net afgesneden. De kleine generator staat er nu alleen voor, met één belasting.

Een merge vergelijkt uitspraken. Hij weet niet wat een net is. Dus geldt dezelfde regel als voor [verschilmodellen](./differences): controleer het *resultaat*. Laat je [regels](./validity), en daarna een loadflow, op het samengevoegde model los. Twee correcte plannen kunnen samen een fout plan opleveren.

## Doe het elke dag {#do-it-every-day}

Het beheer van netmodellen (network model management) is grotendeels dit, jarenlang herhaald met veel mensen. Een paar gewoonten maken het draaglijk:

- Geef elke persoon of elk project een eigen kopie om in te werken. Softwaremensen noemen dat een **branch**.
- Overschrijf nooit een versie. Voeg een nieuwe toe, en schrijf op wie, wanneer en waarom.
- Geef elke versie die de deur uit ging een naam. Als iemand er volgend jaar naar vraagt, kun je die nog openen.
- Voeg vroeg samen. Conflicten groeien met de tijd.

[cimnemom](./own-data#with-cimnemom), de server die bij dit boek hoort, doet deze dingen voor CIM-modellen. De query's op deze pagina laten het idee erachter zien.

*Bron: ENTSO-E CIM-based Network Model Management Implementation Guide, versie 1.0, over versies en wijzigingssets. Ada, Ben en hun plannen zijn verzonnen. Ze horen niet bij de data van ENTSO-E.*

Volgende: [Controleer de vermogensschakelaars](./validate-the-breakers)
