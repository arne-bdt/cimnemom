---
original: "1a58f2499f4f"
---

# Waarom CIM bestaat

Het licht blijft branden omdat veel bedrijven dezelfde berekening maken: wat gebeurt er als deze lijn uitvalt? Voor het antwoord heb je een model van het net nodig. Geen tekening, maar data waarmee een computer kan rekenen.

Geen enkel bedrijf heeft het hele model. Elektriciteit gaat over de grens zonder het te vragen, dus het net van je buren verandert de vermogensstromen in het jouwe. Iedereen heeft de data van alle anderen nodig.

Ze hebben allemaal andere software, en elk pakket heeft zijn eigen bestandsformaat. Met tien programma's heb je tot negentig converters nodig, één voor elk paar en elke richting. Of je spreekt één taal af, en elk programma leert alleen die ene.

Die taal is het **Common Information Model**, CIM.

## Wat CIM is {#what-cim-is}

CIM is een woordenboek met een grammatica. Het zegt welke soorten dingen er in een elektriciteitsnet bestaan, bijvoorbeeld vermogensschakelaars, lijnen en generatoren. Het zegt wat je over elk daarvan kunt vertellen, en hoe ze samenhangen.

Het zegt niet welk net je hebt. Dat is jouw model. CIM geeft je er alleen de woorden voor.

De International Electrotechnical Commission (IEC) onderhoudt CIM. Het model gaat over veel meer dan dit boek: distributienetten, bemetering, assets en elektriciteitsmarkten hebben hun eigen delen.

## Wat CGMES is {#what-cgmes-is}

Een woordenboek voor alles is te groot voor één taak. Twee mensen kunnen allebei perfect CIM spreken en elkaar toch niet begrijpen, omdat de een een waarde wegliet die de ander nodig heeft.

De **Common Grid Model Exchange Standard**, CGMES, dicht dat gat voor transmissienetten. De standaard kiest de nodige delen van CIM, en zegt welke waarden je moet leveren en hoe je ze in bestanden verpakt. De Europese transmissiesysteembeheerders (TSO's) wisselen er hun modellen mee uit. Hun vereniging, ENTSO-E, publiceert er handleidingen, regels en testmodellen voor.

| Norm | Geeft antwoord op |
|---|---|
| IEC 61970-301 | Welke klassen en eigenschappen bestaan er? Dit is de kern van CIM. |
| IEC 61970-501 | Hoe schrijven we de klassen en eigenschappen op als schema (RDFS)? |
| IEC 61970-452 en 456 | Welke daarvan beschrijven de bedrijfsmiddelen, en welke de doorgerekende toestand? |
| IEC 61970-552 | Hoe schrijven we een model als XML-bestand (CIMXML)? |
| IEC 61970-600-1 en 600-2 | Welke delen wisselen we uit, en volgens welke regels? Dit is CGMES. |

Versies doen ertoe. Dit boek gebruikt CGMES 3.0, dat op versie 17 van CIM is gebouwd. Veel echte bestanden gebruiken nog CGMES 2.4.15, dat op CIM 16 is gebouwd. De ideeën zijn hetzelfde, maar sommige namen zijn anders.

## Wie het gebruikt {#who-uses-it}

- **Netbeheerders** beschrijven hun eigen net en geven het model aan anderen.
- **Regionale coördinatiecentra** voegen de modellen van veel netbeheerders samen en sporen gevaarlijke situaties op voordat die zich voordoen.
- **Netplanners** vragen hoe het net er over tien jaar uitziet.
- **Softwareontwikkelaars** lezen en schrijven dit allemaal. Misschien ben je wel dankzij hen hier.

## Waarom er query's in dit boek staan {#why-this-book-has-queries-in-it}

CIM-modellen zijn geschreven in RDF, een algemene taal voor feiten op het web. Dat is goed nieuws: er zijn standaardtools voor RDF, en het maakt die niet uit of de feiten over boeken of over transformatoren gaan.

- **SPARQL** stelt vragen: *welke lijnen vertrekken uit dit station?*
- **SHACL** controleert regels: *heeft elke vermogensschakelaar twee kanten?*

Het grootste deel van dit boek gaat over SPARQL. De regels komen [tegen het einde](./validate-the-breakers), als je weet wat ze moeten controleren.

Je hoeft hier nog niets van te geloven. Laten we naar een net kijken.

*Bronnen: IEC 61970-301, IEC 61970-552 en IEC 61970-600; ENTSO-E CIM-based Network Model Management Implementation Guide, versie 1.0.*

Volgende: [Maak kennis met Svedala](./meet-svedala)
