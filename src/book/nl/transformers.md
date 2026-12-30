---
original: "59877bc97ddd"
---

# Transformatoren en spanningsregeling

Een lijn verbindt twee plaatsen met dezelfde spanning. Een transformator verbindt twee spanningen. Je houdt er ook de spanning mee op peil, want de bedrijfsvoering kan de overzetverhouding veranderen terwijl de transformator gewoon in bedrijf blijft.

Laten we er een bekijken: `FT42_T401` in Norrås. Hij verbindt 400 kV met 130 kV.

## De zijden doen het werk {#the-ends-do-the-work}

<cim-example src="transformer-ends.rq"></cim-example>

Een `cim:PowerTransformer` is bijna leeg. Hij heeft een naam en een plaats. De elektrische waarden horen bij zijn **zijden** (transformer ends), met één `cim:PowerTransformerEnd` voor elke wikkeling. Elke zijde heeft een eigen terminal, en daarmee zit de transformator aan het net vast. Een driewikkeltransformator heeft gewoon drie zijden.

Zijde 1 is de zijde met de hoogste spanning. De waarde `ratedU` is de toegekende spanning, dus de spanning waarvoor de wikkeling is gemaakt. Aan zijde 2 is dat 135 kV, hoewel het knooppunt bij het 130 kV-net hoort. De overzetverhouding volgt uit die twee waarden, en niet uit de nominale spanningen van de knooppunten.

Kijk naar `x`: 2,67 Ω aan zijde 1 en 0 aan zijde 2. De tweede waarde ontbreekt niet. Bij twee wikkelingen geeft een model de impedantie van de complete transformator aan zijde 1, gezien vanaf de hoogspanningszijde. Een programma dat alleen naar zijde 2 kijkt, ziet een transformator zonder enige impedantie.

## De trappenschakelaar {#the-tap-changer}

Sommige wikkelingen hebben niet alleen aansluitingen aan de uiteinden, maar ook op een aantal plaatsen ertussen. Die heten **aftakkingen**. Welke aftakking in gebruik is, bepaalt hoeveel windingen meetellen. Het apparaat dat ertussen omschakelt, is de **trappenschakelaar** (in het Engels *tap changer*). Met elke trap verandert de overzetverhouding een beetje:

<cim-example src="tap-positions.rq"></cim-example>

In Svedala hebben maar 11 transformatoren er een. De gegevens staan weer verdeeld over drie profielen:

| Profiel | Wat erin staat |
|---|---|
| EQ | Welke trappen er zijn, welke neutraal is, en hoeveel één trap verandert |
| SSH | De trapstand die we voor de berekening aannemen |
| SV | De trapstand die de berekening heeft gevonden |

In de neutrale stand gelden de toegekende spanningen precies zoals ze er staan. Elke trap die je daarvan afwijkt, verandert de spanning van *de eigen zijde* met `stepVoltageIncrement`, in procenten. `FT42_T401` staat 12 trappen onder neutraal, met 1% per trap. De factor is dus 0,88.

**Reken het met de hand na.** Op het 400 kV-knooppunt van Norrås staat 446,3 kV. Aan de andere kant verwacht je dan ongeveer:

446,3 · (135 · 0,88) / 400 = 132,6 kV

En wat zegt SV? 132,571 kV. Je hebt de overzetverhouding dus goed begrepen.

::: warning Aan welke zijde zit de trappenschakelaar?
Let op de kolom `end` (zijde). `FT42_T401` heeft zijn aftakkingen aan zijde 2, dus een lagere trap geeft daar een lagere spanning. `ST5_T1` heeft ze aan zijde 1. Daar geeft een lagere trap een *hogere* spanning aan zijde 2. Haal je die twee door elkaar, dan werkt je spanningsregeling precies de verkeerde kant op.
:::

## Wie regelt de spanning? {#who-controls-the-voltage}

Niemand heeft zin om de trappenschakelaar steeds met de hand te verzetten. Dat doet een `cim:TapChangerControl`. Die heeft een streefwaarde en bewaakt één terminal. Voor een trappenschakelaar is een streefwaarde altijd een band, omdat de trappen niet oneindig klein zijn. Met een streefwaarde van 100 kV en een dode band van 2 kV is alles van 99 tot 101 kV goed.

Haalt elke regeling haar streefwaarde?

<cim-example src="voltage-targets.rq"></cim-example>

Vijf van de tien niet. De vier grote transformatoren willen allemaal ongeveer 130 kV en krijgen meer dan 132 kV. Is de berekening fout?

Kijk nog eens naar de tabel met de trapstanden. Deze vier staan op trap 1, lager kan niet. De regeling heeft dus gedaan wat ze kon. De spanning in het 400 kV-net is op dit moment zo hoog dat de trappen niet genoeg zijn. Daar heeft een engineer iets aan: het probleem zit in het 400 kV-net en niet in de transformator.

`ST6_T1` is een ander geval. Die zit maar 0,04 kV buiten zijn band, en heeft nog trappen over. Waarom het programma daar is gestopt, vertelt de data ons niet.

::: tip Probeer het zelf
`cim:TapChangerControl` is een speciaal soort `cim:RegulatingControl`. Generatoren en compensatiemiddelen gebruiken de algemene klasse. Schrijf `cim:RegulatingControl` in het eerste patroon, en haal de regel met `targetDeadband` en de twee regels met `BIND` weg. Haal ook `?band` en `?result` uit de query. Twee rijen hebben een streefwaarde van 0, op een knooppunt met meer dan 400 kV. Wat regelen die? De eigenschap `cim:RegulatingControl.mode` in EQ vertelt het je. De generatoren in deze lijst krijgen [hun eigen pagina](./generators).
:::

Een regeling kan ook uitstaan. Dat zie je aan `cim:RegulatingControl.enabled` in SSH, en de query hierboven vraagt alleen naar regelingen die aanstaan. Daarom ontbreekt `XT201-T1` in de tabel met de streefwaarden. Verbaas je je over een spanning, kijk dan eerst naar deze aan/uit-waarde.

*Bron: klassen en eigenschappen uit de vocabulaires van CGMES 3.0 (IEC 61970-600-2). Het teken en de eenheid van elke waarde staan in het [woordenboek](./dictionary).*

Volgende: [Generatoren en hun spanning](./generators)
