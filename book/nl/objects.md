---
original: "be220f5d0337"
---

# Objecten, klassen en associaties

Doe de deur van Hammarvattnet open en kijk rond. Wat staat er allemaal?

<cim-example src="hammarvattnet-equipment.rq"></cim-example>

Elke rij is een **object**: één ding met een eigen identiteit. De tweede kolom toont zijn **klasse**: wat voor soort ding het is. De klasse bepaalt wat je over het object kunt zeggen. Een vermogensschakelaar kan open zijn. Een rail (in België ook: railstel) niet.

Staat er `cim:` vóór een klasse, dan komt het woord uit CIM. Je kunt `cim:ConformLoad` lezen als "een belasting, in de betekenis van CIM". Conform betekent hier dat de belasting het dagpatroon van haar regio volgt.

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

Is de grootste doos een land? Niet helemaal. Ze staat voor het net van **één netbeheerder**, en elke netbeheerder levert er precies één. Delen meerdere netbeheerders een land, dan heeft elk van hen een eigen regio. Elke regio heeft een eigen identificatie nodig, en geef haar liefst ook een eigen naam. Van de ENTSO-E-regels mogen twee regio's hetzelfde heten, maar dan haal je ze makkelijk door elkaar.

De netbeheerder beslist meestal zelf hoe hij zijn regio in subregio's verdeelt. Er zijn uitzonderingen: een gelijkstroomverbinding met een ander net krijgt een eigen subregio. Ook elk deel van een net dat niet synchroon is met de rest, krijgt er een. Anders zijn die delen bij het samenvoegen niet uit elkaar te houden.

In het bestand met de bedrijfsmiddelen van Svedala vind je de bovenste doos niet. De subregio's verwijzen er alleen naar. Alle netbeheerders moeten het over deze regio's eens zijn. Daarom staan ze in een apart bestand met [gemeenschappelijke data](./boundaries).

Kijk nog eens naar het resultaat van de query. Eén ding uit het schema ontbreekt: de transformator. Die verbindt twee spanningsniveaus en kan dus niet in een van de twee zitten. Hij zit rechtstreeks in het station. Lijnen hebben een vergelijkbaar probleem. Ze verbinden twee stations, dus krijgen ze een eigen container, een `cim:Line`.

Dozen vertellen je waar een ding *is*. Ze vertellen niet waar het *mee verbonden is*. Dat is een andere vraag, met een [eigen pagina](./terminals).

## Hoeveel soorten dingen zijn er? {#how-many-kinds-of-things-are-there}

<cim-example src="svedala-classes.rq"></cim-example>

38 klassen zijn genoeg voor de bedrijfsmiddelen van een heel transmissienet. CIM kent er veel meer, maar niemand gebruikt ze allemaal.

De winnaar is niet de vermogensschakelaar en ook niet de lijn. Het is `cim:Terminal`, met 3.536 objecten. Dat moet wel een belangrijke klasse zijn, en we hebben het er nog niet eens over gehad.

::: tip Probeer het zelf
Verander `"HAMMARVATTNET ST3"` in de eerste query in `"STORFORS AT131"`. Hoeveel rails heeft dat station?
:::

*Bronnen: IEC 61970-301 voor de klassen; de beschrijvingen in de vocabulaires van CGMES 3.0. Voor de regio's: de CGMES 3.0-regel C:600:EQ:GeographicalRegion:EQ__4; ENTSO-E Quality of CGMES Datasets and Calculations, versie 4.1.4; ENTSO-E Boundary and Common Data Exchange Specification, versie 1.0.0.*

Volgende: [Terminals en knooppunten](./terminals)
