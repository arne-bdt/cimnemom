---
original: "6d872f85e10c"
---

# Alles is een triple

CIM geeft ons de woorden. Nu hebben we zinnen nodig.

CIM-data is RDF. RDF staat voor Resource Description Framework, en het kent precies één truc: het zegt alles in zinnen van drie delen.

| Subject | Predicaat | Object |
|---|---|---|
| het 50 kV-niveau | zit in station | Hammarvattnet |
| Hammarvattnet | is een | station |
| Hammarvattnet | heeft de naam | "HAMMARVATTNET ST3" |

Zo'n zin heet een triple. Er zijn geen tabellen, geen kolommen en geen geneste records. Het model met de bedrijfsmiddelen van Svedala is een stapel van 47.725 triples, en verder niets.

## Bekijk één station {#look-at-one-substation}

Deze query vraagt om elke triple waarin Hammarvattnet voorkomt, aan welke kant dan ook.

<cim-example src="triples-of-hammarvattnet.rq"></cim-example>

Het station zelf weet heel weinig: zijn klasse, zijn naam, zijn identificatie en zijn regio. Het heeft geen lijst van zijn spanningsniveaus. De spanningsniveaus verwijzen naar het station, en dat is genoeg. Een vraag kan een pijl in beide richtingen volgen.

Dat verrast mensen die objectmodellen gewend zijn. In CIM staat de verwijzing meestal aan de "veel"-kant. Je zoekt de kinderen van een object dus in de triples *van de kinderen*.

## Dingen en waarden {#things-and-values}

Een object kan twee dingen zijn:

- **Een IRI**, zoals `uuid:090b0ce5-…`. Dat is de identificatie van een ding. Andere triples kunnen er meer over zeggen.
- **Een literal**, zoals `"HAMMARVATTNET ST3"`. Dat is een waarde: tekst, een getal, een datum of een boolean. Daar houdt het spoor op.

IRI's zijn lang. De tabel kort ze in: `uuid:` staat voor `urn:uuid:`, en `cim:` staat voor `http://iec.ch/TC57/CIM100#`. Wijs een cel aan om de volledige tekst te zien. Een query maakt dezelfde afkorting met `PREFIX`.

Triples die een IRI delen, zijn met elkaar verbonden. Zo ontstaat een graaf. Niemand hoefde die als graaf te ontwerpen. Het gebeurt gewoon, omdat twee zinnen over hetzelfde ding gaan.

## Mappen voor triples {#folders-for-triples}

Een netmodel heeft meerdere bestanden, en we willen weten welke triple uit welk bestand kwam. RDF heeft daar iets voor: de **named graph**. Dat is een verzameling triples met een naam, zoals een map. In dit boek volgen de namen altijd hetzelfde patroon:

| Graaf | Inhoud |
|---|---|
| `cgmes:model:EQ` | De bedrijfsmiddelen van het net. `SSH`, `TP` en `SV` hebben hun eigen grafen. |
| `cgmes:header:EQ` | De header van het bestand met de bedrijfsmiddelen |
| `cgmes:schema:EQ` | Het [woordenboek](./dictionary) van het profiel voor de bedrijfsmiddelen |

`GRAPH cgmes:model:EQ { … }` in een query betekent: kijk in deze map. Daarom staat het in bijna elk voorbeeld. Een query die geen graaf noemt, vindt hier niets.

## Een query kan ook triples schrijven {#a-query-can-write-triples-too}

`CONSTRUCT` geeft geen tabel terug. Het geeft nieuwe triples terug. Hier maken we een kortere weg van elke vermogensschakelaar naar zijn station:

<cim-example src="new-triples.rq"></cim-example>

Het predicaat `ex:standsIn` ("staat in") bestond zojuist nog niet. We hebben het verzonnen, en RDF maakte geen bezwaar. Die vrijheid is handig, en ze is ook de reden waarom je straks [regels](./validate-the-breakers) nodig hebt.

::: tip Probeer het zelf
Draai de pijl om. Verander de eerste regel in `CONSTRUCT { ?substation ex:contains ?equipment }`. Verander daarna `cim:Breaker` in `cim:Disconnector`. Hoeveel scheiders heeft Hammarvattnet?
:::

Volgende: [Zoek de vermogensschakelaars](./find-the-breakers)
