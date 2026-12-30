---
original: "400b735781f3"
---

# Lees het etiket: de modelheader

Je krijgt zes bestanden gemaild. Ze heten `final.xml`, `final2.xml` enzovoort. Welke horen bij elkaar?

Vertrouw niet op de bestandsnamen. Elk CIMXML-bestand begint met een header, zoals het etiket op een pot. Die is gedefinieerd in IEC 61970-552:

| Eigenschap | Betekenis |
|---|---|
| `md:Model.profile` | Het profiel van de inhoud, met zijn versie |
| `md:Model.scenarioTime` | Het moment dat het model beschrijft |
| `md:Model.created` | Het moment waarop iemand het bestand heeft geschreven |
| `md:Model.version` | Een getal voor mensen. Het gaat omhoog als de inhoud verandert. |
| `md:Model.modelingAuthoritySet` | Wie verantwoordelijk is voor dit deel van het model |
| `md:Model.DependentOn` | De modellen die dit model nodig heeft |
| `md:Model.Supersedes` | De modellen die dit model vervangt |

De identificatie van de header is de identificatie van het model. Ook dat is een UUID. `DependentOn` en `Supersedes` verwijzen ernaar.

Een header gaat over een model en niet over een net. Daarom heeft hij hier zijn eigen graaf, bijvoorbeeld `cgmes:header:EQ`.

## Volg de keten {#follow-the-chain}

Een loadflowresultaat op zichzelf is een lijst van spanningen op onbekende plaatsen. Bij het resultaat hoort een topologie, bij de topologie een toestand, en bij de toestand horen de bedrijfsmiddelen. Begin bij het resultaat en verzamel alles:

<cim-example src="follow-dependencies.rq"></cim-example>

Het plusteken in `md:Model.DependentOn+` betekent "één of meer stappen". Je krijgt het complete boodschappenlijstje, hoe lang de keten ook is. Elke header staat in een eigen graaf, en een pad [kan zijn graaf niet verlaten](./profiles#folders-or-one-pile). Daarom leggen de vijf regels met `FROM` de headers op één stapel. Dan kan het pad van de ene header naar de volgende lopen.

::: tip Probeer het zelf
Verander `"/StateVariables-EU/3.0"` in `"/Topology-EU/3.0"`. De lijst wordt één rij korter. Welk model staat er niet meer in?
:::

## Twee onbekenden op de lijst {#two-strangers-in-the-list}

Twee rijen hebben geen beschrijving, alleen een identificatie. Ontbreekt er iets? Het model met de bedrijfsmiddelen heeft ze nodig, dus laten we ze in alle grafen zoeken:

<cim-example src="who-is-missing.rq"></cim-example>

Daar zijn ze: de twee boundary-modellen. We vonden hun namen niet omdat hun headers een andere taal spreken. Ze gebruiken `dcat:Dataset` en `dcterms:description`, woorden uit het algemene vocabulaire voor datacatalogi. ENTSO-E beschrijft dit nieuwere soort header in een eigen specificatie. Voorlopig kom je beide soorten tegen. De pagina over [boundaries](./boundaries) laat zien wat er in deze twee modellen zit.

Schrijf je software die headers leest, houd dan rekening met beide.

## Een verouderd resultaat {#the-result-that-is-too-old}

Intussen heeft het coördinatiecentrum Jotunheim de toestand van Svedala bijgewerkt. Dit is het nieuwe SSH-model. De header vertelt eerlijk welk model het vervangt:

<cim-example src="outdated-input.rq"></cim-example>

De rij is een waarschuwing. De topologie is een volkomen geldig bestand, maar het is afgeleid van een toestand die inmiddels achterhaald is. De spanningen zijn op hun beurt uit deze topologie berekend. Combineer je ze met de nieuwe toestand, dan passen de getallen niet bij elkaar, terwijl er aan geen enkel bestand iets te zien is.

Daarom is "neem van elk profiel het nieuwste bestand" geen veilige regel. Begin bij het resultaat, volg `DependentOn`, en zoek daarna naar `Supersedes`. De [boundary](./assembly#the-boundary-is-an-exception) is een uitzondering: bij het samenvoegen geldt de officiële versie, en niet die uit de header.

## Goed om te weten {#good-to-know}

- Een gewijzigd model krijgt een nieuwe identificatie, niet alleen een nieuw versienummer. Anders zie je aan een verwijzing niet of ze het oude of het nieuwe model bedoelt.
- Eén bestand kan meer dan één profiel bevatten. Dan heeft de header meerdere waarden voor `md:Model.profile`, bijvoorbeeld Core Equipment en Short Circuit. Een query naar het profiel geeft dan meerdere rijen terug voor één model.

*Bronnen: IEC 61970-552; ENTSO-E Metadata for Dataset and Distribution Specification, versie 2.4.0; ENTSO-E CGM Building Process Implementation Guide, versie 2.0.*

Volgende: [Is de schakelaar open?](./switch-state)
