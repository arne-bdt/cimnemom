---
original: "64d57062825c"
---

# Het SPARQL-kookboek

Korte recepten om te kopiëren, aan te passen en mee naar huis te nemen. Elk recept draait hier op [Svedala](./meet-svedala), tenzij er iets anders bij staat.

**Voordat je een recept op je eigen data gebruikt:** vergelijk de namen van de grafen. [Deze query](./profiles) toont wat je hebt. Bewaart je server alles in de default graph, haal dan de delen met `GRAPH` en `FROM` weg.

## Wat zit er in dit model? {#what-is-in-this-model}

De eerste query voor elke onbekende dataset. Let op klassen die je niet had verwacht, en op klassen die ontbreken.

<cim-example src="svedala-classes.rq"></cim-example>

## Alles over één object {#everything-about-one-object}

Met de graaf erbij, zodat je ziet welk profiel wat zegt.

<cim-example src="recipe-one-object.rq"></cim-example>

## Wie verwijst naar dit object? {#who-points-to-this-object}

Dezelfde vraag, maar dan andersom. In CIM staat de helft van wat je over een object kunt weten, bij de objecten die ernaar verwijzen.

<cim-example src="recipe-who-refers.rq"></cim-example>

## Alle bedrijfsmiddelen van een station {#all-equipment-of-a-substation}

Een bedrijfsmiddel hoort bij een spanningsniveau, of rechtstreeks bij het station, zoals vaak bij transformatoren. Met `UNION` krijg je ze allebei. Heeft je model ook velden (`cim:Bay`), voeg daar dan een derde patroon voor toe.

<cim-example src="recipe-equipment-per-substation.rq"></cim-example>

## Waar gaan de lijnen van een station heen? {#where-do-the-lines-of-a-substation-go}

Ga van het station naar de knooppunten, volg elke lijn, en kijk waar die uitkomt. Bij de grensverbinding `TieLine_SD-EH2` is dat geen station, want die eindigt op een grenspunt.

<cim-example src="recipe-line-ends.rq"></cim-example>

## Welke waarden ontbreken? {#which-values-are-missing}

Hier zoeken we vermogensschakelaars zonder normale stand. Met een andere klasse en een andere eigenschap vind je andere gaten. Dit recept en het volgende gebruiken het kapotte model uit [Wat betekent "geldig"?](./validity)

<cim-example src="recipe-missing-value.rq"></cim-example>

## Welke verwijzingen leiden nergens heen? {#which-references-lead-nowhere}

Alle verwijzingen naar objecten die in deze graaf geen klasse hebben. Gaat het om verwijzingen naar een ander profiel, voeg dan de graaf daarvan toe met `FROM`.

<cim-example src="recipe-lost-references.rq"></cim-example>

## Is elk knooppunt in balans? {#does-each-bus-balance}

Wat erin gaat, moet er ook weer uit. Deze query toont alleen de topologische knooppunten waar meer dan 1 MW te veel of te weinig is.

<cim-example src="recipe-bus-balance.rq"></cim-example>

Twee knooppunten, met hetzelfde getal maar een tegengesteld teken. Die 203 MW stroomt van het ene knooppunt naar het andere, door de behouden vermogensschakelaar die je al kent uit [Loop door het net](./topology#check-the-topology-processor). Vermogensschakelaars staan niet in de lijst van klassen, dus de query telt hun vermogensstroom niet mee.

## Welke lijnen verliezen het meest? {#which-lines-lose-the-most}

Tel de vermogensstromen aan beide uiteinden van een lijn op. Wat je overhoudt, is onderweg in warmte veranderd.

<cim-example src="recipe-losses.rq"></cim-example>

## Meer recepten in de hoofdstukken {#more-recipes-in-the-chapters}

| Vraag | Pagina |
|---|---|
| Welke vermogensschakelaars heeft een station? | [Zoek de vermogensschakelaars](./find-the-breakers) |
| Hoe vind ik alle subklassen van een klasse? | [Klassen en overerving](./classes) |
| Wat betekent deze eigenschap, en welke eenheid hoort erbij? | [Zoek het op in het woordenboek](./dictionary) |
| Welk profiel staat in welke graaf? | [Eén net, veel profielen](./profiles) |
| Welke modellen heeft dit resultaat nodig? | [De modelheader](./model-header) |
| Welke schakelaars staan niet in hun normale stand? | [Is de schakelaar open?](./switch-state) |
| Wat is met dit knooppunt verbonden? | [Terminals en knooppunten](./terminals) |
| Wat kan ik vanaf dit knooppunt bereiken? | [Loop door het net](./topology) |
| Welke grenswaarden worden overschreden? | [Getallen die liegen](./numbers) |
| Welke knooppunten hebben geen spanning, en hoe vol zit een lijn? | [Een loadflowresultaat lezen](./power-flow) |
| Wie heeft er een lijn aan de grens? | [De grens tussen twee netten](./boundaries#does-everybody-show-up) |
| Zijn de buren het eens? | [Meerdere netten samenvoegen](./assembly) |
| Wat verandert een verschilmodel? | [Stuur alleen de wijzigingen](./differences) |

## Als een query niets oplevert {#when-a-query-returns-nothing}

SPARQL waarschuwt je niet. Loop deze lijst af:

1. Kloppen de namen van alle eigenschappen? `cim:Switch.opne` mag, maar levert niets op.
2. Klopt de naamruimte? `http://iec.ch/TC57/CIM100#` hoort bij CGMES 3.0. Oudere modellen gebruiken een andere.
3. Kijk je in de juiste [graaf](./profiles)? Een query zonder `GRAPH` of `FROM` ziet alleen de default graph.
4. Vraag je naar een superklasse, terwijl de data de [subklasse](./classes) noemt?
5. Hebben beide kanten van de join dezelfde [identificaties](./identity)?
6. Vergelijk je [tekst met een getal](./numbers)?
7. Ontbreekt er een waarde in de data, en ben je `OPTIONAL` vergeten?

Haal dan de regels een voor een weg tot er rijen verschijnen. De laatste regel die je hebt weggehaald, is de dader.
