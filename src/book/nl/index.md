---
original: "e90744c110dc"
---

# Semantische gids voor CIM/CGMES

Een netmodel is een graaf: vermogensschakelaars zitten in spanningsniveaus, spanningsniveaus horen bij stations, en lijnen verbinden de stations met elkaar.
Deze gids legt de taal uit die netbeheerders voor zulke modellen gebruiken, en laat zien hoe je vragen stelt aan zo'n graaf.

Je hoeft niets te installeren en niets van CIM te weten. Alle voorbeelden draaien gewoon in je browser. Sleutel eraan, maak ze stuk, en druk op **Herstellen** als je de eerste versie terug wilt.

Begin hier: [Waarom CIM bestaat](./why-cim).

## Kies je route {#pick-your-path}

**Dit is allemaal nieuw voor mij.** Begin bovenaan en lees gewoon door. De pagina's zijn kort, en op de meeste wacht een kleine opdracht.

**Ik ken elektriciteitsnetten, maar geen RDF.** Blader snel door de inleiding. Neem daarna de tijd voor [Alles is een triple](./what-is-rdf), [Zoek de vermogensschakelaars](./find-the-breakers) en [Tellen en optellen](./count-and-add). Ga verder met [Profielen](./profiles) en lees door tot en met [Resultaten van de loadflow](./power-flow). Identiteit, Klassen en het woordenboek bewaar je voor later.

**Ik ken RDF, maar geen elektriciteitsnetten.** De inleiding is voor jou geschreven, en dan vooral [Terminals en knooppunten](./terminals).

**Ik schrijf software voor CIM.** De valkuilen staan in [Identiteit](./identity), [Klassen](./classes), [De modelheader](./model-header) en [Getallen](./numbers).

**Ik ontwerp systemen die modellen uitwisselen.** Kijk bij [Netgrenzen](./boundaries), [Meerdere netten samenvoegen](./assembly), [Verschilmodellen](./differences) en [Wat betekent "geldig"?](./validity)

**Ik heb nú een query nodig.** Pak er een uit het [SPARQL-kookboek](./cookbook).

**Ik zoek alleen een begrip of een onderwerp.** Er is een lijst met [afkortingen](./abbreviations), en een pagina over alles wat [niet in dit boek staat](./not-covered).

## Over de voorbeelden {#about-the-examples}

De voorbeelden gebruiken Svedala, een synthetisch transmissienet uit de [ReliCapGrid](https://github.com/entsoe/ReliCapGrid)-testmodellen van ENTSO-E (licentie CC BY-SA 4.0). Niemand krijgt er stroom van, maar het heeft de omvang en de eigenaardigheden van een echt model. [Over de data](./about-the-data) vertelt precies wat we gebruiken en wat we hebben veranderd.

Wil je vragen stellen aan je eigen model? Druk dan onder een voorbeeld op **Mijn endpoint gebruiken**. De query gaat dan naar jouw SPARQL-server en nergens anders heen. [Gebruik je eigen net](./own-data) laat zien hoe je zo'n server opzet.
