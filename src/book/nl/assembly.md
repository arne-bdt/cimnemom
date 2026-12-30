---
original: "db0fbb58ff96"
---

# Buren: meerdere netten samenvoegen

Stroom stopt niet bij de grens, modellen wel. Svedala beschrijft alleen Svedala, en de buur Belgovia beschrijft alleen Belgovia. Nu moet iemand de stukken aan elkaar leggen. Dat is een legpuzzel: de randen moeten passen.

## De afgesproken rand {#the-agreed-edge}

De [boundary](./boundaries) bevat de punten waar beide kanten elkaar ontmoeten. De truc zit in de gedeelde identificatie: beide modellen verwijzen naar hetzelfde knooppunt. Voeg je de triples samen, dan zijn de twee lijnen verbonden. Daar komt geen lijm aan te pas.

De eerste vraag [ken je al](./boundaries#does-everybody-show-up): heeft elke kant bij elk punt een lijn? Voor de grens tussen Svedala en Belgovia is het antwoord ja. We kunnen dus verder.

## Vertelt iedereen hetzelfde verhaal? {#does-everybody-tell-the-same-story}

Zolang Svedala in zijn eentje rekent, weet het niets van het net van Belgovia. Daarom zet het een `cim:EquivalentInjection` (equivalente injectie) op de boundary: "de rest van de wereld neemt hier zoveel vermogen af". Belgovia doet aan zijn kant hetzelfde.

Wat uit het ene net vertrekt, moet in het andere aankomen. De twee waarden moeten dus even groot zijn en een tegengesteld teken hebben:

<cim-example src="boundary-balance.rq"></cim-example>

De eerste twee punten kloppen precies. Bij het derde is er een verschil van 0,02 MW. Dat stelt niets voor, maar interessant is het wel: bij de eerste twee zijn de getallen op elkaar afgestemd, en bij het derde waarschijnlijk niet.

In de praktijk zijn de verschillen veel groter als de individuele modellen binnenkomen, omdat beide kanten hun prognose apart hebben gemaakt. Bij het samenvoegen moeten de waarden dus eerst op elkaar worden afgestemd. Pas daarna kun je de vermogensstromen van het hele net berekenen.

## Voordat je samenvoegt {#before-you-merge}

- Gebruiken alle modellen dezelfde versie van de boundary en van de gemeenschappelijke data? Vergelijk `md:Model.DependentOn` in de [headers](./model-header).
- Beschrijven ze hetzelfde moment? Vergelijk `md:Model.scenarioTime`.
- Beschrijven twee modellen hetzelfde object? Buiten de boundary moet het antwoord nee zijn. Controleer het:

<cim-example src="shared-identifiers.rq"></cim-example>

Nul rijen. Dat is nu eens precies wat we willen.

- Houd elk model in zijn eigen graaf. Klopt de som niet, dan wil je weten wie je moet bellen.

*Bronnen: ENTSO-E Boundary and Common Data Exchange Specification, versie 1.0.0; ENTSO-E CGM Building Process Implementation Guide, versie 2.0.*

Volgende: [Stuur alleen de wijzigingen](./differences)
