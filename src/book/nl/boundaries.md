---
original: "765407553b05"
---

# De grens tussen twee netten

Een grensverbinding begint in Svedala en eindigt in Belgovia. Van wie is het punt in het midden? Als elke kant een eigen punt verzint, heeft de lijn een gat dat niemand ziet. Als één kant alleen beslist, moet de andere elke wijziging volgen.

Het antwoord van CGMES is een klein extra model, het grensmodel of de **boundary**. Beide kanten spreken het samen af, en beide kanten verwijzen ernaar.

```
Svedala                   boundary                     Belgovia
lijn ── terminal ──►  gedeeld knooppunt  ◄── terminal ── lijn
```

## Wat zit erin? {#what-is-in-it}

Heel weinig, en dat is de bedoeling. Svedala heeft twee boundaries, één voor elke buur:

<cim-example src="boundary-points.rq"></cim-example>

Drie klassen doen het werk:

- `cim:ConnectivityNode` is het elektrische punt. Hierop sluiten de lijnen van beide kanten aan.
- `nc:BoundaryPoint` zegt dat dit knooppunt bijzonder is: een grenspunt. Het noemt de plaats aan elke kant.
- `nc:BoundaryPointBorder` groepeert de punten en noemt de twee partijen.

## Hoe herken je een boundary? {#how-do-you-recognise-a-boundary}

Lange tijd was dat makkelijk. Een boundary had een eigen profiel. Kijk nu naar de headers van deze twee bestanden:

<cim-example src="boundary-headers.rq"></cim-example>

Het trefwoord `BD` vertelt je dat dit een boundary is. Geen enkel profiel vertelt je dat, want de regels zijn in de loop van de tijd veranderd:

| Versie | Profiel van een boundary | Trefwoord van het profiel |
|---|---|---|
| CGMES 2.4.15 | Equipment Boundary en Topology Boundary | EQBD en TPBD |
| CGMES 3.0, eerste editie | Equipment Boundary | EQBD |
| CGMES 3.0 met de boundary-specificatie van 2024 | Core Equipment, hetzelfde profiel als voor een net. Equipment Boundary is er alleen voor de overgang. | EQ |

Het profiel beantwoordt dus de vraag "welke woorden staan er in het bestand?", en niet meer "waar is het bestand voor?". Het trefwoord in de nieuwere header beantwoordt die tweede vraag. ENTSO-E geeft precies dit voorbeeld: een boundary en een net kunnen hetzelfde profiel gebruiken, en verschillende trefwoorden houden ze uit elkaar. Een oude header heeft zo'n trefwoord niet. Dan moet je het ergens anders vandaan weten.

::: warning De inhoud is geen bewijs
Een netmodel kan de grenspunten herhalen die het gebruikt. "Het bevat grenspunten" betekent dus niet "het is een boundary".
:::

Dit boek geeft boundaries hun eigen graafnamen. Dan verwart geen enkele query ze met een net, welk profiel het bestand ook noemt:

| Graaf | Inhoud |
|---|---|
| `cgmes:model:EQ` | De bedrijfsmiddelen van het net Svedala |
| `cgmes:boundary:EQ` | Alle boundaries van Svedala samen |
| `cgmes:boundary-header:EQ` | De headers daarvan |

Svedala heeft twee boundary-bestanden, maar de query's zien één graaf. Dezelfde query werkt dus voor een net met één buur en voor een net met tien buren. De klasse `nc:BoundaryPointBorder` vertelt je nog steeds welk punt bij welke grens hoort.

::: tip Let op de klasse, niet op de naam
Oudere boundaries markeren hun punten met `eu:BoundaryPoint`. De nieuwere gebruiken `nc:BoundaryPoint`, uit een andere naamruimte. Vindt je query geen grenspunten, kijk dan eerst naar de prefix.
:::

## Een model met gaten {#a-model-with-holes}

De kolom `needs` (heeft nodig) van de headers toont nog een bestand: de **gemeenschappelijke data** (common data). Die bevat dingen die van iedereen zijn, bijvoorbeeld de standaardspanningen en de regio's. Alle partijen zijn het erover eens, en niemand verandert ze op eigen houtje.

Gemeenschappelijke data heeft hetzelfde probleem als een boundary. Het bestand gebruikt het profiel Core Equipment, dus het ziet eruit als een net. In dit boek staat het in de grafen `cgmes:common:EQ` en `cgmes:common-header:EQ`.

::: warning Oudere boundaries bevatten de gemeenschappelijke data
Het aparte bestand is een regel van de nieuwere ENTSO-E-specificatie, en het werkt met CGMES 3.0. In oudere data zitten de standaardspanningen en de regio's in de boundary. Is `cgmes:common:EQ` leeg, zoek ze dan in `cgmes:boundary:EQ`.
:::

In de nieuwere bestanden mag gemeenschappelijke data niet in de boundary staan. Anders heeft elke grens haar eigen idee van 380 kV.

De bedrijfsmiddelen van Svedala zijn dus niet compleet zonder de andere bestanden. Hoe vaak verwijzen ze ernaar?

<cim-example src="boundary-references.rq"></cim-example>

Kijk eerst naar de boundaries. Svedala heeft zeven grensverbindingen. Aan het einde van elke verbinding zit ook een injectie die de buur vervangt. Dat zijn samen 14 bedrijfsmiddelen, en die gebruiken allemaal een knooppunt en een container uit een boundary.

Zonder de boundary leiden deze 14 terminals nergens heen. Zonder de gemeenschappelijke data kent geen enkele lijn haar spanning. **Laad eerst de boundaries en de gemeenschappelijke data, en beoordeel pas daarna het model.**

## Komt iedereen opdagen? {#does-everybody-show-up}

Nu voegen we het net van Belgovia toe. Wie heeft er bij elk grenspunt een lijn?

<cim-example src="boundary-sides.rq"></cim-example>

- De drie `Bouchala`-punten zijn in orde. Van elke kant komt er een lijn aan.
- De vier `Parila`-punten hebben alleen een lijn uit Svedala. Dit is de grens met Espheim, en niemand heeft ons het model van Espheim gegeven. In een echt proces vraag je er nu om.
- `Madgar4-Leyva1` heeft helemaal geen lijn. De boundary kent een punt dat geen van beide modellen gebruikt.

Elk bestand is op zichzelf correct. Alleen een controle over alle modellen heen vindt de gaten.

::: tip Probeer het zelf
Haal het woord `OPTIONAL` met de bijbehorende accolades weg en laat de regels daarbinnen staan. Hoeveel rijen blijven er over? En waarom is deze versie van de query gevaarlijk?
:::

## Eén lijn, twee helften {#one-line-two-halves}

Elke kant beschrijft haar eigen helft van een grensverbinding. De complete lijn staat in geen enkel bestand. Je krijgt haar alleen via het gedeelde knooppunt:

<cim-example src="tie-lines.rq"></cim-example>

De twee helften staan in serie, dus je telt de reactanties op. De variabele `?voltage` komt in beide netten voor en in de gemeenschappelijke data. Een rij verschijnt alleen als beide kanten dezelfde standaardspanning gebruiken. Dat werkt omdat geen van beide kanten een eigen kopie van "380 kV" heeft.

::: tip Probeer het zelf
Deel `?x1` door `?km1`, en `?x2` door `?km2`. Voor welke lijn hebben beide helften dezelfde waarde per kilometer?
:::

## Goed om te weten {#good-to-know}

- **De identificatie van het knooppunt is een belofte.** Verandert die, dan moeten alle netten aan deze grens meeveranderen. Spreek eerst een nieuwe versie van de boundary af.
- **Eén bestand per grens** is praktisch. Een wijziging tussen Svedala en Espheim raakt Belgovia dan niet.
- **Een kopie kan correct zijn.** Loopt de grens door een station, dan mogen beide netten de gedeelde objecten van de boundary herhalen. Ze moeten dezelfde identificaties houden. Het programma dat de netten samenvoegt, moet ze herkennen. Hetzelfde geldt voor gemeenschappelijke data, en daar heeft het gemeenschappelijke bestand altijd gelijk.
- **Ook boundaries bevatten fouten.** Als je SHACL kent, [controleren we de grens](./validity#the-border-needs-a-check-too) en vinden we er een.

*Bronnen: ENTSO-E Boundary and Common Data Exchange Specification, versie 1.0.0; ENTSO-E Metadata for Dataset and Distribution Specification, versie 2.4.0; de vocabulaires van CGMES 3.0.*

Volgende: [Buren: meerdere netten samenvoegen](./assembly)
