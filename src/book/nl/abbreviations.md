---
original: "53850902bcb4"
---

# Afkortingen

De korte woorden van dit boek en van de documenten van ENTSO-E, met de pagina die ze uitlegt.

## Profielen {#profiles}

| Kort | Voluit | Pagina |
|---|---|---|
| DL | Diagram Layout (diagramindeling) | [Een tekening en een kaart](./exchange#a-drawing-and-a-map) |
| DY | Dynamics (dynamica) | [Niet in dit boek](./not-covered) |
| EQ | Core Equipment (bedrijfsmiddelen) | [Van één net naar het geheel](./exchange) |
| EQBD | Equipment Boundary (bedrijfsmiddelen van de boundary) | [Netgrenzen](./boundaries#how-do-you-recognise-a-boundary) |
| GL | Geographical Location (geografische ligging) | [Een tekening en een kaart](./exchange#a-drawing-and-a-map) |
| OP | Operation (bedrijfsvoering) | [Niet in dit boek](./not-covered) |
| SC | Short Circuit (kortsluiting) | [Niet in dit boek](./not-covered) |
| SSH | Steady State Hypothesis (stationaire aannames) | [Van één net naar het geheel](./exchange) |
| SV | State Variables (toestandsvariabelen) | [Resultaten van de loadflow](./power-flow) |
| TP | Topology (topologie) | [Topologie](./topology) |
| TPBD | Topology Boundary (topologie van de boundary), alleen in versies vóór CGMES 3.0 | [Netgrenzen](./boundaries#how-do-you-recognise-a-boundary) |

## Elektriciteitsnetten {#power-systems}

| Kort | Voluit | Betekenis |
|---|---|---|
| CGM | Common grid model (gemeenschappelijk netwerkmodel) | De netten van veel netbeheerders [samen](./exchange#from-individual-to-common) |
| DSO | Distribution system operator (distributiesysteembeheerder, DSB) | Beheert een regionaal of lokaal net. |
| HVDC | High-voltage direct current (hoogspanningsgelijkstroom) | Een verbinding voor gelijkstroom, met een converter aan elk uiteinde |
| IGM | Individual grid model (individueel netwerkmodel) | Het model van [één netbeheerder](./exchange#from-individual-to-common) |
| MAS | Modelling authority set | Het deel van een model waar [één partij](./model-header) verantwoordelijk voor is |
| N-1 | Alle elementen op één na | [Wat als een lijn uitvalt?](./power-flow#what-if-a-line-fails) |
| PATL | Permanent admissible transmission loading (permanent toelaatbare belasting) | De [grenswaarde](./numbers#is-the-line-overloaded) zonder einde |
| RCC | Regional coordination centre (regionaal coördinatiecentrum) | Voegt de modellen van zijn regio samen. |
| TATL | Temporarily admissible transmission loading (tijdelijk toelaatbare belasting) | Een [grenswaarde](./numbers#is-the-line-overloaded) voor enkele minuten |
| TSO | Transmission system operator (transmissiesysteembeheerder, TSB) | Beheert het hoogspanningsnet van een land of van een deel daarvan. |

## Normen en data {#standards-and-data}

| Kort | Voluit | Betekenis |
|---|---|---|
| CGMES | Common Grid Model Exchange Standard | [De regels voor de uitwisseling](./why-cim#what-cgmes-is) |
| CIM | Common Information Model | [De woorden voor een elektriciteitsnet](./why-cim#what-cim-is) |
| CIMXML | CIM als XML | [Het bestandsformaat](./identity#the-mrid) |
| ENTSO-E | European Network of Transmission System Operators for Electricity | Publiceert de profielen en de testdata van dit boek. |
| IEC | International Electrotechnical Commission | Onderhoudt CIM. |
| IRI | Internationalized Resource Identifier | [Het adres van een ding](./what-is-rdf#things-and-values) in RDF |
| mRID | Master resource identifier | [De identificatie van een object](./identity#the-mrid) |
| NC | Network code (netcode) | Een Europese verordening. De netcodeprofielen staan [niet in dit boek](./not-covered). |
| RDF | Resource Description Framework | [Feiten als triples](./what-is-rdf) |
| RDFS | RDF Schema | De taal van de [woordenboeken](./dictionary) |
| DX-PROF | Profiles Vocabulary van het W3C, van zijn groep voor de uitwisseling van datasets (DX) | [Wat betekent "geldig"?](./validity#who-tells-you-which-graphs) |
| SHACL | Shapes Constraint Language | [Regels voor data](./validate-the-breakers) |
| SPARQL | SPARQL Protocol and RDF Query Language | [Vragen aan data](./find-the-breakers). De eerste letter staat echt voor het woord zelf. |
| UUID | Universally unique identifier | Het lange willekeurige getal in een mRID |

Ontbreekt er een woord? Misschien is het de naam van een klasse of van een eigenschap. Vraag het dan aan het [woordenboek](./dictionary).

*Bronnen: de vocabulaires van CGMES 3.0 voor de profielen en grenswaarden; de pagina's in de tabellen voor alle andere woorden.*
