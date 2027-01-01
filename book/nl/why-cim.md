---
original: "24ba1ad6e537"
---

# Waarom CIM bestaat

Het licht blijft branden doordat veel bedrijven steeds hetzelfde uitrekenen: wat gebeurt er als deze lijn uitvalt? Om dat te weten, heb je een model van het net nodig. Geen tekening, maar data waarmee een computer kan rekenen.

Geen enkel bedrijf heeft het hele model. Stroom steekt de grens over zonder te vragen of dat mag, dus het net van je buren heeft invloed op de vermogensstromen in het jouwe. Iedereen heeft de data van alle anderen nodig.

Maar iedereen werkt met zijn eigen software, en in de loop der jaren is een handvol bestandsformaten gangbaar geworden. Je kunt het ene omzetten in het andere, alleen beschrijven ze niet allemaal hetzelfde. Het ene formaat kent elke schakelaar, het andere alleen de knooppunten die overblijven als de schakelaars gesloten zijn. Onderweg gaat er dus iets verloren, en de partners moeten het telkens opnieuw eens worden over de details. Of je spreekt één taal af die voor dat alles woorden heeft, en dan hoeft elk programma alleen die te leren.

Die taal is het **Common Information Model**, CIM.

## Wat CIM is {#what-cim-is}

CIM is een woordenboek met een grammatica. Het legt vast welke soorten dingen er in een elektriciteitsnet bestaan, bijvoorbeeld vermogensschakelaars, lijnen en generatoren. Ook legt het vast wat je over elk daarvan kunt vertellen, en hoe ze samenhangen.

Hoe jouw net eruitziet, staat er niet in. Dat vertelt je model. CIM levert er alleen de woorden voor.

De International Electrotechnical Commission (IEC) beheert CIM. Het model omvat veel meer dan dit boek: distributienetten, bemetering, assets en elektriciteitsmarkten hebben hun eigen delen.

## Wat CGMES is {#what-cgmes-is}

Een woordenboek waar alles in staat, is te groot voor één taak. Twee mensen kunnen allebei vloeiend CIM spreken en elkaar toch niet begrijpen, omdat er bij de één een waarde ontbreekt die de ander nodig heeft.

De **Common Grid Model Exchange Standard**, CGMES, lost dat op voor transmissienetten. De standaard kiest de delen van CIM die daarvoor nodig zijn, en schrijft voor welke waarden je moet leveren en hoe je ze in bestanden zet. De Europese transmissiesysteembeheerders (TSO's) wisselen er hun modellen mee uit. Hun vereniging, ENTSO-E, publiceert er handleidingen, regels en testmodellen voor.

| Norm | Geeft antwoord op |
|---|---|
| IEC 61970-301 | Welke klassen en eigenschappen bestaan er? Dit is de kern van CIM. |
| IEC 61970-501 | Hoe schrijven we de klassen en eigenschappen op als schema (RDFS)? |
| IEC 61970-452 en 456 | Welke daarvan beschrijven de bedrijfsmiddelen, en welke de doorgerekende toestand? |
| IEC 61970-552 | Hoe schrijven we een model als XML-bestand (CIMXML)? |
| IEC 61970-600-1 en 600-2 | Welke delen wisselen we uit, en volgens welke regels? Dit is CGMES. |

Let wel op de versie. Dit boek gebruikt CGMES 3.0, dat op versie 17 van CIM is gebaseerd. In de praktijk zijn er nog veel bestanden in CGMES 2.4.15, dat op CIM 16 is gebaseerd. De ideeën zijn hetzelfde, maar sommige namen zijn anders.

## Wie het gebruikt {#who-uses-it}

- **Netbeheerders** beschrijven hun eigen net en geven het model aan anderen.
- **Regionale coördinatiecentra** voegen de modellen van veel netbeheerders samen en sporen gevaarlijke situaties op voordat ze ontstaan.
- **Netplanners** willen weten hoe het net er over tien jaar uitziet.
- **Softwareontwikkelaars** lezen en schrijven dit allemaal. Misschien is het wel hun schuld dat je dit boek leest.

## Waarom er query's in dit boek staan {#why-this-book-has-queries-in-it}

CIM-modellen zijn geschreven in RDF, een algemene taal voor feiten op het web. Dat is goed nieuws: voor RDF bestaan er standaardtools, en die maken geen onderscheid tussen feiten over boeken en feiten over transformatoren.

- **SPARQL** stelt vragen: *welke lijnen vertrekken uit dit station?*
- **SHACL** controleert regels: *heeft elke vermogensschakelaar twee kanten?*

Het grootste deel van dit boek gaat over SPARQL. De regels komen [tegen het einde](./validate-the-breakers), als je weet wat ze moeten controleren.

Je hoeft ons niet op ons woord te geloven. Kijk zelf maar: we pakken er een net bij.

*Bronnen: IEC 61970-301, IEC 61970-552 en IEC 61970-600; ENTSO-E CIM-based Network Model Management Implementation Guide, versie 1.0.*

Volgende: [Maak kennis met Svedala](./meet-svedala)
