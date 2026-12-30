---
original: "4babd46918b7"
---

# De schakelaar die niet bestaat

Svedala heeft vermogensschakelaars en scheiders. Allebei zijn het schakelaars. Laten we dus om alle schakelaars vragen:

<cim-example src="switch-exact.rq"></cim-example>

Nul rijen. De query klopt, en de data klopt ook. Wat is er gebeurd?

## Een vermogensschakelaar zegt niet dat hij een schakelaar is {#a-breaker-does-not-say-that-it-is-a-switch}

In CIM is een vermogensschakelaar (breaker) een soort schakelaar met beveiliging (protected switch), en die is weer een soort schakelaar (switch). Dit is een deel van de klassenboom:

```
IdentifiedObject
└─ PowerSystemResource
   └─ Equipment
      └─ ConductingEquipment
         └─ Switch
            ├─ Disconnector
            ├─ GroundDisconnector
            ├─ Fuse
            └─ ProtectedSwitch
               ├─ LoadBreakSwitch
               └─ Breaker
                  └─ DisconnectingCircuitBreaker
```

Maar de data zegt alleen dat een ding `a cim:Breaker` is. Elk object noemt zijn meest specifieke klasse, en verder niets. Jij en ik vullen de rest in ons hoofd aan. SPARQL doet dat niet. Het zoekt de triples die er staan.

## De snelle weg: vraag naar een eigenschap {#the-quick-way-ask-for-a-property}

Voor een eerste antwoord heb je de boom niet nodig. Alles wat een normale stand heeft, is een schakelaar. Vraag dus naar de eigenschap, en laat de klasse open:

<cim-example src="switch-by-property.rq"></cim-example>

Daar zijn ze: 1.470 schakelaars. Eigenschappen worden geërfd, maar ze houden de naam van de klasse waarin ze zijn gedefinieerd. Een vermogensschakelaar heeft dus `cim:Switch.open` en `cim:Equipment.inService`. Een `cim:Breaker.open` bestaat niet. Schrijf je die toch, dan krijg je een leeg resultaat zonder foutmelding.

Deze truc werkt alleen als elke schakelaar de waarde ook echt heeft. Een ontbrekende waarde kun je niet vinden met de eigenschap die ontbreekt. Voor een controle heb je de boom nodig.

## Haal de boom erbij {#bring-the-tree}

De boom zelf is ook RDF. Hij staat in het woordenboek van elk profiel, en hier is dat de graaf `cgmes:schema:EQ`. Je kunt van de vermogensschakelaar naar de top klimmen:

<cim-example src="class-tree.rq"></cim-example>

Combineer nu beide grafen. Het eerste patroon vindt alle soorten schakelaars, en het tweede vindt de objecten:

<cim-example src="switch-subclasses.rq"></cim-example>

Dezelfde getallen. De ster in `rdfs:subClassOf*` betekent "nul of meer stappen". Die nul is belangrijk: zo blijven objecten erin die rechtstreeks een `cim:Switch` zijn.

Sommige servers kunnen deze klim voor je doen. Ze noemen dat inferentie of redeneren (reasoning). Dan werkt ook de eerste query. Zorg dat je weet wat voor server je hebt, want dezelfde query geeft verschillende antwoorden.

::: tip Probeer het zelf
Vervang `cim:Switch` in de laatste query door `cim:ConductingEquipment`. Hoeveel soorten bedrijfsmiddelen in Svedala kunnen stroom geleiden? Gebruik daarna `cim:Breaker`, en verander de ster in een plusteken (één of meer stappen). Wie verdwijnt er?
:::

*Bron: de klassenboom van de vocabulaires van CGMES 3.0.*

Volgende: [Zoek het op in het woordenboek](./dictionary)
