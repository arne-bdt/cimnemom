---
original: "8fbbfbd5115b"
---

# Eén net, veel profielen

Je hebt de profielen in de [inleiding](./exchange) leren kennen: EQ is wat we hebben gebouwd, SSH is wat we aannemen, TP is wat elektrisch gezien één punt is, en SV is wat er uit de berekening komt. Elk profiel heeft zijn eigen graaf. Dit zijn alle grafen van Svedala en zijn woordenboeken, met het aantal objecten in elke graaf:

<cim-example src="list-graphs.rq"></cim-example>

Het eerste deel van een naam vertelt waarvoor de data dient, en het tweede deel is het profiel. `cgmes:model:EQ` is een net. `cgmes:common:EQ` bevat [objecten die alle netten delen](./boundaries#a-model-with-holes), zoals de standaardspanningen. `cgmes:boundary:EQ` is de [grens tussen twee netten](./boundaries).

## Koppelen over profielen heen {#join-across-profiles}

Hoeveel vermogen neemt de belasting in Hammarvattnet af, en bij welke spanning? De naam staat in EQ, de belasting in SSH, het topologische knooppunt in TP en de spanning in SV. Geen enkel bestand kan dat in zijn eentje beantwoorden.

<cim-example src="join-profiles.rq"></cim-example>

De variabelen doen het werk. `?consumer` staat in EQ en SSH, `?terminal` staat in EQ en TP, en `?b` staat in TP en SV. Dat werkt omdat alle profielen dezelfde identificaties gebruiken.

::: tip Probeer het zelf
Haal de regel met `cim:EnergyConsumer.p` uit de SSH-graaf en zet hem tussen de accolades van de EQ-graaf. Nul rijen. De eigenschap bestaat wel, maar je zoekt nu in de verkeerde map. Geeft een query niets terug, controleer dan altijd het profiel.
:::

## Of gooi alles op één hoop {#or-pour-everything-into-one-bowl}

Maakt het je niet uit waar iets vandaan komt? Dan voegt `FROM` de grafen voor één query samen. Dit zijn de grootste belastingen van Svedala:

<cim-example src="merge-graphs.rq"></cim-example>

Dat is korter, en een pad kan nu door alle profielen lopen. Het nadeel: je ziet niet meer welk profiel wat heeft gezegd.

## Mappen of één stapel? {#folders-or-one-pile}

`GRAPH` en `FROM` lijken op elkaar, maar je keuze bepaalt hoe ver een pad kan komen. Denk aan mappen op een bureau:

```
GRAPH: kijk in één map
┌─── EQ ────┐ ┌──── TP ────┐ ┌─── SV ───┐
│ belasting │ │ knooppunt  │ │ spanning │
└───────────┘ └────────────┘ └──────────┘
Een pad kan zijn map niet verlaten.

FROM: leg de bladen op één stapel
┌─ EQ + TP + SV ────────────────────────┐
│ belasting ──► knooppunt ──► spanning  │
└───────────────────────────────────────┘
Een pad kan door alles heen lopen.
```

- **`GRAPH`** opent één map. Alles tussen de accolades moet in die map staan, ook elke stap van een pad. Om in een andere map verder te gaan, heb je een tweede `GRAPH` nodig, en een variabele die in beide staat.
- **`FROM`** haalt de bladen uit de genoemde mappen en legt ze op één stapel. Die stapel is de **default graph** van de query. Dat is wat een patroon ziet als er geen `GRAPH` omheen staat.

Die twee gaan niet samen. Met `FROM` liggen er geen mappen meer op het bureau, dus een `GRAPH` in dezelfde query vindt niets. Heb je ze toch allebei nodig, noem de mappen dan nog eens met `FROM NAMED`.

Vindt een pad niets, vraag dan eerst: liggen al zijn stappen in dezelfde map?

::: tip Probeer het zelf
Haal alle vier de regels met `FROM` weg. Zonder `GRAPH` en zonder `FROM` ziet een query alleen de default graph, en in dit boek is die leeg. Sommige servers tonen in plaats daarvan alle grafen samen. Dat is een kwestie van instellingen, en het verklaart waarom je zo vaak hoort: "Bij mij werkt het wel."
:::

## Twee profielen, één object {#two-profiles-one-object}

Een object kan in meerdere grafen staan. Dit zeggen ze over één vermogensschakelaar in Storfors:

<cim-example src="shared-objects.rq"></cim-example>

EQ en SSH zeggen allebei dat het een `cim:Breaker` is. EQ kent de naam en de normale stand, en SSH kent de huidige stand. Voeg je de grafen samen, dan blijft er van de dubbele triple één over. RDF telt niet hoe vaak iemand hetzelfde zegt.

## Wie maakt het object, en wie beschrijft het alleen? {#who-creates-and-who-only-describes}

Je wilt de vermogensschakelaar bewerken, of gewoon alle vermogensschakelaars tellen. Bij welke van de twee grafen moet je dan zijn? Het zou mooi zijn als de data je zelf vertelde dat de vermogensschakelaar in EQ ter wereld komt, en dat SSH er alleen iets aan toevoegt.

De woordenboeken weten het. Een klasse die objecten kan hebben, heeft het kenmerk `uml:concrete`. Voegt het profiel alleen feiten toe aan objecten die ergens anders zijn gemaakt, dan staat er bij de klasse ook het woord `Description`:

<cim-example src="who-creates.rq"></cim-example>

EQ maakt vermogensschakelaars, en SSH beschrijft ze. Een verbindingsknooppunt komt uit EQ, of uit een boundary, die een eigen woordenboek heeft: EQBD. TP zegt daarna bij welk topologisch knooppunt het hoort. Dat topologische knooppunt zelf wordt door TP gemaakt.

Programma's hebben veel aan deze truc. Een eigenschap zoals `cim:IdentifiedObject.name` staat in veel profielen. Een formulier dat die eigenschap voor elk profiel apart toont, brengt iedereen in de war. Vraag het aan het profiel dat het object maakt, en je krijgt één object met één naam. Onze [webinterface](https://github.com/arne-bdt/cimnemom/tree/main/backup) doet precies dat.

Koppel nu de woordenboeken aan de data. Hoeveel objecten maakt elke graaf van Svedala?

<cim-example src="created-objects.rq"></cim-example>

Kijk naar SSH. Het beschrijft duizenden objecten, zoals het hoort. Maar het lijkt ook 279 objecten te maken. Hoe kan een aanname nou iets maken?

<cim-example src="hidden-equipment.rq"></cim-example>

Dat kan ook niet. Dit zijn lijnen, rails en transformatoren uit EQ. SSH wil zeggen of ze in bedrijf zijn, maar zijn woordenboek heeft er geen klasse voor. Dus gebruikt het de algemene klasse `cim:Equipment`, en het gepubliceerde woordenboek markeert die klasse niet als beschrijving.

Met een beetje logica kun je de regel repareren: een profiel dat vermogensschakelaars alleen beschrijft, kan geen bedrijfsmiddelen in het algemeen maken, want een vermogensschakelaar *is* een bedrijfsmiddel. Heeft een subklasse het kenmerk, doe dan alsof de klasse zelf het ook heeft. In alle profielen van CGMES 3.0 verandert daardoor alleen deze ene klasse.

::: tip Probeer het zelf
Verander `cim:Breaker` in de eerste query van dit deel in `cim:PowerTransformer`. Waar is SSH? Nu weet je waarom het `cim:Equipment` nodig had.
:::

*Bronnen: IEC 61970-600-2 voor de profielen; de vocabulaires van CGMES 3.0.*

Volgende: [Lees het etiket: de modelheader](./model-header)
