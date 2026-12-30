---
original: "22d383a379eb"
---

# Objecten, klassen en associaties

Doe de deur van Hammarvattnet open en kijk rond. Wat staat er allemaal?

<cim-example src="hammarvattnet-equipment.rq"></cim-example>

Elke rij is een **object**: één ding met een eigen identiteit. De tweede kolom toont zijn **klasse**, het soort ding dat het is. De klasse bepaalt wat je over het object kunt zeggen. Een vermogensschakelaar kan open zijn. Een rail (in België ook: railstel) niet.

`cim:` voor een klasse betekent dat het woord uit CIM komt. Je kunt `cim:ConformLoad` lezen als "een belasting, in de betekenis van CIM". Conform betekent dat ze het dagelijkse patroon van haar regio volgt.

## Drie dingen die je over een object kunt zeggen {#three-things-to-say-about-an-object}

- Zijn **klasse**: dit is een `cim:Breaker`, een vermogensschakelaar.
- Zijn **attributen**: eenvoudige waarden, zoals de naam "FS50-ST3_L1-S".
- Zijn **associaties**: verwijzingen naar andere objecten, zoals het spanningsniveau waar het in zit.

De namen van attributen en associaties hebben twee delen, met een punt ertussen. `cim:Switch.open` is het attribuut `open` van de klasse `Switch`. `cim:Equipment.EquipmentContainer` is de associatie van een bedrijfsmiddel (equipment) naar zijn container.

## Dozen in dozen {#boxes-in-boxes}

Containers brengen orde in een model. De grootste doos staat bovenaan:

| Niveau | Klasse | Hier |
|---|---|---|
| Regio | `cim:GeographicalRegion` | Svedala |
| Subregio | `cim:SubGeographicalRegion` | ZON_TYPNÄT_50 |
| Station | `cim:Substation` | HAMMARVATTNET ST3 |
| Spanningsniveau | `cim:VoltageLevel` | HAMMARVATT_5_ST3 |
| Bedrijfsmiddel | `cim:Breaker` en andere | FS50-ST3_L1-S |

Is de grootste doos een land? Niet precies. Ze staat voor het net van **één netbeheerder**, en elke netbeheerder stuurt er precies één. Delen meerdere netbeheerders een land, dan heeft elk van hen een eigen regio. Die regio's kunnen dezelfde naam hebben, maar nooit dezelfde identificatie.

De netbeheerder beslist meestal zelf hoe hij zijn regio in subregio's verdeelt. Er zijn uitzonderingen: een gelijkstroomverbinding met een ander net krijgt een eigen subregio. Dat geldt ook voor elk deel van een net dat niet synchroon is met de rest, omdat die delen bij het samenvoegen uit elkaar te houden moeten zijn.

In het bestand met de bedrijfsmiddelen van Svedala vind je de bovenste doos niet. De subregio's verwijzen er alleen naar. Alle netbeheerders moeten het over deze regio's eens zijn, dus staan ze in een apart bestand met [gemeenschappelijke data](./boundaries).

Kijk nog eens naar het resultaat van de query. Er ontbreekt één ding uit het schema: de transformator. Die verbindt twee spanningsniveaus, dus hij kan niet in een van de twee zitten. Hij zit rechtstreeks in het station. Lijnen hebben een vergelijkbaar probleem. Ze verbinden twee stations, dus krijgen ze een eigen container, een `cim:Line`.

Dozen vertellen je waar een ding *is*. Ze vertellen niet waar het *mee verbonden is*. Dat is een andere vraag, met een [eigen pagina](./terminals).

## Hoeveel soorten dingen zijn er? {#how-many-kinds-of-things-are-there}

<cim-example src="svedala-classes.rq"></cim-example>

38 klassen zijn genoeg voor de bedrijfsmiddelen van een heel transmissienet. CIM kent er veel meer, maar niemand gebruikt ze allemaal.

De winnaar is niet de vermogensschakelaar en niet de lijn. Het is `cim:Terminal`, met 3.536 objecten. Die moet wel belangrijk zijn, en we hebben hem nog niet eens genoemd.

::: tip Probeer het zelf
Verander `"HAMMARVATTNET ST3"` in de eerste query in `"STORFORS AT131"`. Hoeveel rails heeft dat station?
:::

*Bronnen: IEC 61970-301 voor de klassen; de beschrijvingen in de vocabulaires van CGMES 3.0. Voor de regio's: de CGMES 3.0-regel C:600:EQ:GeographicalRegion:EQ__4; ENTSO-E Quality of CGMES Datasets and Calculations, versie 4.1.4; ENTSO-E Boundary and Common Data Exchange Specification, versie 1.0.0.*

Volgende: [Terminals en knooppunten](./terminals)
