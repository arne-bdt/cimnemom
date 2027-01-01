---
original: "8ebd6a1fd281"
---

# Gebruik je eigen net

**cimnemom wordt op dit moment opnieuw gebouwd; wat hier over cimnemom staat, geldt voor de eerste versie.**

Svedala is een mooie plek, maar jij hebt een echt net. Op deze pagina laat je de voorbeelden los op je eigen data.

Je model blijft op je computer. Het boek stuurt je query's naar het adres dat je invult, en nergens anders heen.

## Je hebt een SPARQL-server nodig {#you-need-a-sparql-server}

Een SPARQL-server laadt RDF-data en beantwoordt query's via HTTP. Deze twee werken goed met dit boek:

| Server | Goed voor |
|---|---|
| [cimnemom](https://github.com/arne-bdt/cimnemom) | CIMXML-bestanden, precies zoals je ze krijgt. cimnemom kent modelheaders, verschilmodellen en datatypes, en bewaart elke versie. Het project is nog jong, dus gebruik het om te experimenteren. |
| [Apache Jena Fuseki](https://jena.apache.org/documentation/fuseki2/) | Alle soorten RDF. Fuseki heeft zich ruimschoots bewezen en wordt veel gebruikt. |

## Met cimnemom {#with-cimnemom}

De [README](https://github.com/arne-bdt/cimnemom/blob/main/backup/docs/first-system.md#start-cimnemom) laat zien hoe je de server start. Om bestanden te laden, gebruik je de pagina "Import and export" van de [webinterface](./work-with-cimnemom#bring-in-your-data), of de commando's in de [handleiding voor clients](https://github.com/arne-bdt/cimnemom/blob/main/backup/docs/client-guide.md#first-steps). Laad eerst de RDFS-bestanden van je profielen. Die vertellen cimnemom welke waarden getallen zijn en welke [tekst](./numbers). ENTSO-E publiceert ze voor [CGMES 3.0](https://github.com/entsoe/CGMES-AP) en voor de [netcodes](https://github.com/entsoe/NC-AP).

cimnemom gebruikt dezelfde graafnamen als dit boek: `cgmes:model:EQ`, `cgmes:header:EQ`, `cgmes:schema:EQ` enzovoort. Je kunt de voorbeelden dus zonder wijziging op je model uitvoeren. Bevat je dataset meerdere netten, geef dan in het adres aan welk net je wilt. In een [studie](./work-with-cimnemom#try-something-without-a-risk) geef je ook het uur op, bijvoorbeeld `http://localhost:8080/study/sparql?scenarioTime=2022-06-16T23:30:00Z&mas=http://svedala.sd/CGMES`. De query zelf blijft hetzelfde. Alle [boundaries](./boundaries) samen staan in `cgmes:boundary:EQ`, en gemeenschappelijke data staat in `cgmes:common:EQ`.

::: warning Boundary-bestanden met de oudere header
cimnemom leest beide soorten [headers](./model-header). Bij `dcat:Dataset` zie je aan een trefwoord dat het bestand een boundary is. Bij `md:FullModel` kan een boundary-bestand voor CGMES 3.0 het profiel Core Equipment noemen, net als een net. Aan de header is het verschil dan niet te zien, en het bestand **wordt als net geladen**. Zeg het er dus zelf bij: kies "boundary" in het veld "Content" op de pagina "Import and export", of importeer met de parameter `kind=boundary`. Voor gemeenschappelijke data gebruik je "common data" of `kind=common`.
:::

Een goede eerste test is Svedala zelf. Laad de [originele bestanden](https://github.com/entsoe/ReliCapGrid), en vergelijk je resultaten met de resultaten op deze pagina's.

## Met Fuseki {#with-fuseki}

Start Fuseki met een lege dataset in het geheugen:

```sh
java -jar fuseki-server.jar --localhost --mem /grid
```

Het adres is `http://localhost:3030/grid/sparql`. Let op twee dingen:

- Fuseki leest RDF/XML, maar het kent de speciale regels van CIMXML niet. Lees [de valkuil met het basisadres](./identity#the-trap) voordat je je bestanden laadt, anders staan je vermogensschakelaars er dubbel in.
- Je kiest de graafnamen zelf. Laad elk bestand in een graaf met een naam uit dit boek, bijvoorbeeld `cgmes:model:EQ`. Dan vinden de voorbeelden je data.

Het snelst gaat het met de bestanden van dit boek. Het zijn TriG-bestanden met alle graafnamen erin. Download <a href="./data/svedala.trig.txt" download="svedala.trig">svedala.trig</a> en stuur het naar de server:

```sh
curl -X POST -H "Content-Type: application/trig" --data-binary @svedala.trig http://localhost:3030/grid/data
```

Schrijf in PowerShell `curl.exe`.

## Verbinden {#connect}

1. Druk onder een voorbeeld op **Mijn endpoint gebruiken** en vul het adres in. Het blijft op alle pagina's actief tot je het tabblad sluit.
2. Druk op **Uitvoeren**.

Probeer het hier. Deze query toont alle grafen van een dataset, en is dus een goede eerste vraag:

<cim-example src="list-graphs.rq"></cim-example>

Heten je grafen anders dan in dit boek, pas dan de namen in de voorbeelden aan. Bij regels is er een apart veld voor de grafen, onder de tekst. Voordat een regel op jouw data draait, meldt het boek hoe groot de grafen zijn, want de browser moet ze laden.

Wil je terug naar Svedala, druk dan op **Voorbeelddata gebruiken**.

## Als het verbinden niet lukt {#when-it-does-not-connect}

- **Safari** blokkeert een beveiligde pagina die `http://localhost` aanroept. Gebruik Chrome, Edge of Firefox.
- **Chrome en Edge** vragen of deze pagina je lokale netwerk mag bereiken. Sta dat toe.
- **De server moet deze pagina toelaten.** Die regel heet CORS. Fuseki laat standaard alle pagina's toe. cimnemom laat dit boek toe, maar alleen voor query's. Een webpagina kan je data daar dus niet veranderen.

## Oudere modellen {#older-models}

De voorbeelden gebruiken CGMES 3.0. Modellen in CGMES 2.4.15 gebruiken een oudere naamruimte. Verander eerst de prefix:

```sparql
PREFIX cim: <http://iec.ch/TC57/2013/CIM-schema-cim16#>
```

Dat is genoeg voor vragen over namen, containers, terminals, schakelstanden, spanningen en vermogensstromen. Maar niet voor alle pagina's, want er is meer veranderd dan alleen de prefix:

| Onderwerp | CGMES 2.4.15 | CGMES 3.0, zoals in dit boek |
|---|---|---|
| [Grenswaarden](./numbers) | Eén waarde, `cim:CurrentLimit.value` in EQ | `normalValue` in EQ, en `value` in SSH |
| [Boundary](./boundaries) | De profielen EQBD en TPBD | Eén bestand; nieuwere bestanden hebben het profiel EQ |
| [Profiel in de header](./model-header) | Bijvoorbeeld `http://entsoe.eu/CIM/EquipmentCore/3/1` | Bijvoorbeeld `http://iec.ch/TC57/ns/CIM/CoreEquipment-EU/3.0` |
| Uitbreidingen van ENTSO-E | De naamruimte `http://entsoe.eu/CIM/SchemaExtension/3/1#` | `http://iec.ch/TC57/CIM100-European#` |
| In bedrijf | Alleen als resultaat, in SV | `cim:Equipment.inService` in SSH, en het resultaat in SV |
| [Identificaties](./identity) | Niet altijd een UUID | Een UUID |

Ook de regels in dit boek horen bij CGMES 3.0. Voor oudere modellen moet je ze eerst aanpassen.
