---
original: "cb7836eeb63b"
---

# Maak kennis met Svedala

Dit is Svedala. Hier breng je de rest van het boek door.

<SvedalaMap />

Svedala is een synthetisch net. ENTSO-E publiceert het als deel van ReliCapGrid, een verzameling modellen om software mee te testen. In het noorden drijven rivieren de generatoren aan. Het midden heeft het meeste vermogen nodig. Dus stroomt het vermogen naar het zuiden.

## Een rondleiding {#take-the-tour}

Druk op **Uitvoeren**. Hoe de query werkt, doet er nog niet toe, dat komt later. Deze geeft een lijst van alle stations (in België: onderstations) met hun regio.

<cim-example src="svedala-substations.rq"></cim-example>

Het zijn er 56. De regio's heten zones: `ZON_NORR` is het noorden, `ZON_MITT` het midden en `ZON_SYDVÄST` het zuidwesten. De twee zones met `TYPNÄT` zijn typische regionale en lokale netten van 50 kV en 10 kV.

## Wie maakt het vermogen, en wie neemt het af? {#who-makes-the-power-and-who-takes-it}

<cim-example src="power-balance.rq"></cim-example>

De query telt, en telt op. Dat leer je [later](./count-and-add). Een negatief getal betekent dat er vermogen het net *in* gaat. Dus 33 machines leveren 9.073 MW. De 73 belastingen nemen 8.243 MW af, en 623 MW verlaat Svedala via zeven lijnen naar de buren.

Dat klopt niet helemaal. Er ontbreekt ongeveer 208 MW. Waar is dat gebleven?

<cim-example src="svedala-losses.rq"></cim-example>

Dat verwarmt de lucht rond lijnen en transformatoren. Bijna alles is nu verklaard, en je hebt net je eerste plausibiliteitscontrole van een netmodel gedaan.

## Maak kennis met je thuisstation {#meet-your-home-substation}

Een net van 56 stations is te groot om uit je hoofd te kennen. Eén klein station is dat niet. Onderaan op de kaart, aan het einde van een dunne lijn, ligt Hammarvattnet:

<HammarvattnetDiagram />

Er komen twee lijnen van 50 kV binnen. Een transformator verlaagt de spanning naar 10 kV. Daar levert een kleine waterkrachtgenerator 4,2 MW, neemt een belasting 0,75 MW af, en gaat de rest het net in.

We komen hier steeds weer terug: we zoeken de vermogensschakelaars, lopen erdoorheen, plannen er onderhoud en maken het, tegen het einde, stuk.

::: tip Probeer het zelf
Verander in de eerste query `ORDER BY DESC(?voltageLevels) ?substation` in `ORDER BY ?region ?substation`. Welke regio heeft de meeste stations?
:::

Volgende: [Objecten, klassen en associaties](./objects)
