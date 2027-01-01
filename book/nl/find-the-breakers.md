---
original: "e5cea15ff6b3"
---

# Zoek de vermogensschakelaars

Nu ga je zelf query's schrijven. We beginnen klein: hoe heten de vermogensschakelaars van Svedala?

<cim-example src="first-query.rq"></cim-example>

Een SPARQL-query is een patroon met gaten. Je schrijft triples, en waar je het antwoord niet weet, zet je een variabele, met een vraagteken ervoor.

- `?breaker a cim:Breaker` past op elk ding dat een vermogensschakelaar is. Het woordje `a` betekent "is een".
- `?breaker cim:IdentifiedObject.name ?name` past op zijn naam. Het is dezelfde variabele als hierboven, dus gaat het ook om dezelfde vermogensschakelaar.
- `SELECT` zegt welke variabelen je wilt zien. `ORDER BY` sorteert, en `LIMIT` stopt na tien rijen.

::: tip Probeer het zelf
Haal de regel met `LIMIT` weg. Het boek toont maximaal 100 rijen, dus je ziet niet alle 439 vermogensschakelaars. Wil je ze tellen? Verander dan `SELECT ?name` in `SELECT (COUNT(?name) AS ?n)` en haal ook `ORDER BY ?name` weg.
:::

## Welk station, en is de schakelaar open? {#which-substation-and-is-it-open}

Aan een lijst met namen heb je niet veel. Laten we naar twee stations kijken, Hammarvattnet en Storfors, en de schakelstand erbij zetten.

<cim-example src="breakers.rq"></cim-example>

Alle vermogensschakelaars van Hammarvattnet zijn gesloten. In Storfors staat er één open. [Onthoud die](./switch-state).

Een vermogensschakelaar kent zijn station niet. Hij kent alleen de container waar hij in zit, en die container is een spanningsniveau. Het spanningsniveau kent het station. De query zet beide stappen in één regel:

```sparql
cim:Equipment.EquipmentContainer/cim:VoltageLevel.Substation ?s
```

De `/` betekent "en ga dan verder met". Zo'n weg heet een property path.

Het laatste patroon kijkt in een tweede graaf. De vermogensschakelaar staat in EQ, en zijn stand in SSH. De variabele `?b` verbindt die twee.

`VALUES` geeft de query een lijst om mee te beginnen. Daardoor is deze query ook zo snel: ze hoeft maar naar twee stations te kijken en niet naar 56.

Ook de puntkomma is een afkorting, en wel voor "en hetzelfde subject heeft ook …".

## De stations die verdwijnen {#the-substations-that-disappear}

Hoeveel vermogensschakelaars heeft elk station?

<cim-example src="breakers-per-substation.rq"></cim-example>

`GROUP BY` maakt één rij voor elk station, en `COUNT` telt de vermogensschakelaars daarin. De [volgende pagina](./count-and-add) legt beide uit. Kijk hier eerst naar de getallen.

Veel kleine stations hebben er geen enkele. Je ziet ze alleen dankzij het woord `OPTIONAL`. Dat betekent: voeg dit toe als het kan, maar laat de rij hoe dan ook staan.

::: tip Probeer het zelf
Haal `OPTIONAL` met de bijbehorende accolades weg en laat de twee regels daarbinnen staan. Het kleinste getal in de lijst is nu 2. De stations zonder vermogensschakelaar zijn weg, en niemand die je waarschuwt.
:::

Dit is de meest voorkomende verrassing in SPARQL. Een patroon dat nergens op past, is geen fout. De rij is er gewoon niet.

Volgende: [Tellen en optellen](./count-and-add)
