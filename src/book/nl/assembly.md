---
original: "08000adc87c8"
---

# Buren: meerdere netten samenvoegen

Vermogen stopt niet bij de grens. Modellen wel. Svedala beschrijft alleen Svedala, en de buur Belgovia beschrijft alleen Belgovia. Nu legt iemand de stukken aan elkaar. Het is een legpuzzel, en de randen moeten passen.

## De afgesproken rand {#the-agreed-edge}

De [boundary](./boundaries) bevat de punten waar beide kanten elkaar ontmoeten. De truc is de gedeelde identificatie. Beide modellen verwijzen naar hetzelfde knooppunt. Voeg de triples samen, en de twee lijnen zijn verbonden. Lijm is niet nodig.

De eerste vraag ken je al: heeft elke kant bij elk punt een lijn? Voor de grens tussen Svedala en Belgovia is het antwoord ja. We kunnen dus verder.

## Vertelt iedereen hetzelfde verhaal? {#does-everybody-tell-the-same-story}

Zolang Svedala alleen werkt, weet het niets van het net van Belgovia. Het zet een `cim:EquivalentInjection` (equivalente injectie) op de boundary: "de rest van de wereld neemt hier zoveel vermogen af". Belgovia doet hetzelfde van zijn kant.

Wat uit het ene net vertrekt, moet in het andere aankomen. De twee waarden moeten dus even groot zijn en een tegengesteld teken hebben:

<cim-example src="boundary-balance.rq"></cim-example>

De eerste twee punten zijn perfect. Het derde heeft een verschil van 0,02 MW. Dat is niets, en toch is het interessant: de eerste twee getallen zijn op elkaar afgestemd, en het derde waarschijnlijk niet.

In het echt zijn de verschillen veel groter als de individuele modellen binnenkomen, omdat de twee kanten hun prognoses apart hebben gemaakt. Het samenvoegproces moet de waarden op elkaar afstemmen voordat het de vermogensstromen van het hele net berekent.

## Voordat je samenvoegt {#before-you-merge}

- Gebruiken alle modellen dezelfde versie van de boundary en van de gemeenschappelijke data? Vergelijk `md:Model.DependentOn` in de [headers](./model-header).
- Beschrijven ze hetzelfde moment? Vergelijk `md:Model.scenarioTime`.
- Beschrijven twee modellen hetzelfde object? Buiten de boundary moet het antwoord nee zijn. Controleer het:

<cim-example src="shared-identifiers.rq"></cim-example>

Nul rijen. Voor één keer is dat precies wat we willen.

- Houd elk model in zijn eigen graaf. Als de som niet klopt, wil je weten wie je moet bellen.

*Bronnen: ENTSO-E Boundary and Common Data Exchange Specification, versie 1.0.0; ENTSO-E CGM Building Process Implementation Guide, versie 2.0.*

Volgende: [Stuur alleen de wijzigingen](./differences)
