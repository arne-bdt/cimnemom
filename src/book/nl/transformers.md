---
original: "58a7d3400f1d"
---

# Transformatoren en spanningsregeling

Een lijn verbindt twee plaatsen met dezelfde spanning. Een transformator verbindt twee spanningen. Hij is ook het middel om de spanning op peil te houden, want de bedrijfsvoering kan zijn overzetverhouding veranderen terwijl hij in bedrijf is.

Laten we er één nemen: `FT42_T401` in Norrås. Hij verbindt 400 kV met 130 kV.

## De zijden doen het werk {#the-ends-do-the-work}

<cim-example src="transformer-ends.rq"></cim-example>

Een `cim:PowerTransformer` is bijna leeg. Hij heeft een naam en een plaats. De elektrische waarden horen bij zijn **zijden** (transformer ends), met één `cim:PowerTransformerEnd` voor elke wikkeling. Elke zijde heeft haar eigen terminal, en zo zit de transformator in het net. Een driewikkeltransformator heeft gewoon drie zijden.

Zijde 1 is de zijde met de hoogste spanning. De waarde `ratedU` is de toegekende spanning, waarvoor de wikkeling is gemaakt. Aan zijde 2 is die 135 kV, hoewel het knooppunt bij het 130 kV-net hoort. De overzetverhouding volgt uit de twee getallen van de zijden, en niet uit de nominale spanningen van de knooppunten.

Kijk naar `x`: 2,67 Ω aan zijde 1 en 0 aan zijde 2. De tweede waarde ontbreekt niet. Bij twee wikkelingen geeft een model de impedantie van de complete transformator aan zijde 1, gezien vanaf de hoogspanningszijde. Een programma dat alleen zijde 2 neemt, vindt een transformator zonder enige impedantie.

## De trappenschakelaar {#the-tap-changer}

Sommige wikkelingen hebben aftakkingen. Een trappenschakelaar (tap changer) kiest er één uit, en de overzetverhouding verandert in kleine trappen:

<cim-example src="tap-positions.rq"></cim-example>

Slechts 11 transformatoren van Svedala hebben er een. De feiten staan weer in drie profielen:

| Profiel | Het zegt |
|---|---|
| EQ | Welke trappen er zijn, welke neutraal is, en hoeveel één trap verandert |
| SSH | De trapstand die we voor de berekening aannemen |
| SV | De trapstand die de berekening heeft gevonden |

In de neutrale stand kloppen de toegekende spanningen zoals ze zijn. Elke trap die je daarvan afwijkt, verandert de spanning van *de eigen zijde* met `stepVoltageIncrement`, in procenten. `FT42_T401` staat 12 trappen onder neutraal, met 1% per trap. De factor is dus 0,88.

**Reken het met de hand na.** Het 400 kV-knooppunt van Norrås heeft 446,3 kV. De andere kant moet dan ongeveer dit hebben:

446,3 · (135 · 0,88) / 400 = 132,6 kV

En SV zegt 132,571 kV. Nu weet je dat je de overzetverhouding goed hebt begrepen.

::: warning Aan welke zijde zit de trappenschakelaar?
De kolom `end` (zijde) is belangrijk. `FT42_T401` heeft zijn aftakkingen aan zijde 2, dus een lagere trap geeft daar een lagere spanning. `ST5_T1` heeft ze aan zijde 1. Daar geeft een lagere trap een *hogere* spanning aan zijde 2. Verwissel die twee, en je spanningsregeling gaat de verkeerde kant op.
:::

## Wie regelt de spanning? {#who-controls-the-voltage}

Niemand wil de trappenschakelaar met de hand verdraaien. Een `cim:TapChangerControl` doet dat. Die heeft een streefwaarde en bewaakt één terminal. Voor een trappenschakelaar is een streefwaarde altijd een band, omdat de trappen niet oneindig klein zijn. Met een streefwaarde van 100 kV en een dode band van 2 kV is alles van 99 tot 101 kV goed.

Haalt elke regeling haar streefwaarde?

<cim-example src="voltage-targets.rq"></cim-example>

Vijf van de tien niet. De vier grote transformatoren willen allemaal ongeveer 130 kV en krijgen meer dan 132 kV. Is de berekening fout?

Kijk nog eens naar de tabel met de trapstanden. Deze vier staan op trap 1, en 1 is de laagste trap. De regeling heeft alles gedaan wat ze kon. De spanning in het 400 kV-net is op dit moment zo hoog dat de trappen niet genoeg zijn. Dat is een echte boodschap voor een engineer: kijk naar de spanning van het 400 kV-net, en niet naar de transformator.

`ST6_T1` is een ander geval. Die mist zijn band maar met 0,04 kV, en heeft nog trappen over. De data vertelt ons niet waarom het programma daar is gestopt.

::: tip Probeer het zelf
`cim:TapChangerControl` is een speciaal soort `cim:RegulatingControl`. Generatoren en compensatiemiddelen gebruiken de algemene klasse. Schrijf `cim:RegulatingControl` in het eerste patroon, en haal de regel met `targetDeadband` en de twee regels met `BIND` weg. Haal ook `?band` en `?result` uit de query. Twee rijen hebben een streefwaarde van 0, bij een knooppunt met meer dan 400 kV. Wat regelen die? De eigenschap `cim:RegulatingControl.mode` in EQ vertelt het je. De generatoren in deze lijst krijgen [hun eigen pagina](./generators).
:::

Een regeling kan ook uit staan. Dat zegt `cim:RegulatingControl.enabled` in SSH, en de query hierboven vraagt alleen naar regelingen die aan staan. De regeling die in de tabel met de streefwaarden ontbreekt, is `XT201-T1`. Kijk naar deze aan/uit-waarde voordat je je over een spanning verbaast.

*Bron: klassen en eigenschappen uit de vocabulaires van CGMES 3.0 (IEC 61970-600-2). Het teken en de eenheid van elke waarde staan in het [woordenboek](./dictionary).*

Volgende: [Generatoren en hun spanning](./generators)
