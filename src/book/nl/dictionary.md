---
original: "8cd92b64f690"
---

# Zoek het op in het woordenboek

Wat betekent `cim:ACLineSegment.bch`? Je kunt het op het web opzoeken, of het gewoon aan de data vragen.

CGMES publiceert voor elk profiel een vocabulaire. Dat is een woordenboek in RDF: elke klasse en elke eigenschap heeft er een trefwoord met een beschrijving. In dit boek staan de woordenboeken in de grafen `cgmes:schema:EQ`, `cgmes:schema:SSH` enzovoort.

<cim-example src="dictionary.rq"></cim-example>

`bch` is dus de capacitieve susceptantie van de lijn (charging susceptance). De tekst komt van de mensen die de norm hebben gemaakt. Daar kan geen pagina van dit boek tegenop, dus maak er een gewoonte van om hier eerst te kijken.

::: tip Probeer het zelf
Verander `cim:ACLineSegment` in `cim:Conductor`. Daarvan erft een lijn haar lengte.
:::

## Waarden en hun eenheden {#values-and-their-units}

Volgens de data heeft lijn CL13 `x = 16`. Zestien wat? Het woordenboek kent het type van elke eigenschap, en het type heeft een eenheid. Koppel het model aan zijn woordenboek:

<cim-example src="dictionary-values.rq"></cim-example>

Het voorvoegsel `k` vóór de eenheid `m` maakt er kilometers van. Lees de laatste rij twee keer: lijn CL13 is 0,01 km lang. Tien meter, voor een lijn tussen twee stations? Daar [komen we op terug](./validity#step-3-can-this-be-true).

## Hetzelfde woord in twee woordenboeken {#the-same-word-in-two-dictionaries}

Waar kan een model zeggen dat iets open is?

<cim-example src="dictionary-profiles.rq"></cim-example>

In twee profielen, met twee betekenissen. De ene is invoer voor een berekening, en de andere is het resultaat ervan. Wat een triple betekent, hangt dus ook af van het profiel waar hij uit komt.

::: tip Probeer het zelf
Verander `"open"@en` in `"p"@en`. Hoeveel verschillende dingen in CGMES hebben een `p`? De `@en` is een taalaanduiding: de tekst is Engels.
:::

*Bron: de vocabulaires van CGMES 3.0 in de ENTSO-E Application Profiles Library.*

Volgende: [Eén net, veel profielen](./profiles)
