---
original: "890110c5accb"
---

# Alles is een triple

CIM geeft ons de woorden. Nu hebben we zinnen nodig.

CIM-data is RDF. RDF staat voor Resource Description Framework, en het kent precies één kunstje: het zegt alles in zinnen van drie delen.

| Subject | Predicaat | Object |
|---|---|---|
| het 50 kV-niveau | zit in station | Hammarvattnet |
| Hammarvattnet | is een | station |
| Hammarvattnet | heeft de naam | "HAMMARVATTNET ST3" |

Zo'n zin heet een triple. Er zijn geen tabellen, geen kolommen en geen geneste records. Het model met de bedrijfsmiddelen van Svedala is een stapel van 47.725 triples, en verder niets.

## Bekijk één station {#look-at-one-substation}

Deze query vraagt alle triples op waarin Hammarvattnet voorkomt, vooraan of achteraan.

<cim-example src="triples-of-hammarvattnet.rq"></cim-example>

Het station zelf weet heel weinig: zijn klasse, zijn naam, zijn identificatie en zijn regio. Het heeft geen lijst van zijn spanningsniveaus. De spanningsniveaus verwijzen naar het station, en dat is genoeg. Een query kan een pijl namelijk in beide richtingen volgen.

Wie objectmodellen gewend is, kijkt daarvan op. In CIM staat de verwijzing meestal aan de "veel"-kant. Je zoekt de kinderen van een object dus in de triples *van de kinderen*.

## Dingen en waarden {#things-and-values}

Het object van een triple kan twee dingen zijn:

- **Een IRI**, zoals `uuid:090b0ce5-…`. Dat is de identificatie van een ding. Andere triples kunnen er meer over zeggen.
- **Een literal**, zoals `"HAMMARVATTNET ST3"`. Dat is een waarde: tekst, een getal, een datum of een boolean. Daar houdt het spoor op.

IRI's zijn lang. De tabel kort ze in: `uuid:` staat voor `urn:uuid:`, en `cim:` staat voor `http://iec.ch/TC57/CIM100#`. Ga met de muis op een cel staan om de volledige tekst te zien. In een query maak je dezelfde afkorting met `PREFIX`.

Triples die een IRI delen, zijn met elkaar verbonden. Zo ontstaat een graaf. Niemand hoeft die te ontwerpen: hij ontstaat vanzelf doordat twee zinnen over hetzelfde ding gaan.

## Mappen voor triples {#folders-for-triples}

Een netmodel bestaat uit meerdere bestanden, en we willen weten welke triple uit welk bestand komt. RDF heeft daar iets voor: de **named graph**. Dat is een verzameling triples met een naam, een soort map dus. In dit boek volgen de namen altijd hetzelfde patroon:

| Graaf | Inhoud |
|---|---|
| `cgmes:model:EQ` | De bedrijfsmiddelen van het net. `SSH`, `TP` en `SV` hebben hun eigen grafen. |
| `cgmes:header:EQ` | De header van het bestand met de bedrijfsmiddelen |
| `cgmes:schema:EQ` | Het [woordenboek](./dictionary) van het profiel voor de bedrijfsmiddelen |

`GRAPH cgmes:model:EQ { … }` in een query betekent: kijk in deze map. Daarom kom je het in bijna elk voorbeeld tegen. Een query die geen graaf noemt, vindt hier niets.

## Een query kan ook triples schrijven {#a-query-can-write-triples-too}

`CONSTRUCT` geeft geen tabel terug, maar nieuwe triples. Hier maken we een snelkoppeling van elke vermogensschakelaar naar zijn station:

<cim-example src="new-triples.rq"></cim-example>

Het predicaat `ex:standsIn` ("staat in") bestond net nog niet. We hebben het zelf verzonnen, en RDF vond het prima. Die vrijheid is handig, maar ze is ook de reden waarom je straks [regels](./validate-the-breakers) nodig hebt.

::: tip Probeer het zelf
Draai de pijl om. Verander de eerste regel in `CONSTRUCT { ?substation ex:contains ?equipment }`. Verander daarna `cim:Breaker` in `cim:Disconnector`. Hoeveel scheiders heeft Hammarvattnet?
:::

Volgende: [Zoek de vermogensschakelaars](./find-the-breakers)
