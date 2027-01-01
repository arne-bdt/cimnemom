---
original: "160a1f8c70c0"
---

# Maak kennis met Svedala

Dit is Svedala. Hier breng je de rest van het boek door.

<SvedalaMap />

Svedala is een synthetisch net. ENTSO-E publiceert het als onderdeel van ReliCapGrid, een verzameling modellen om software mee te testen. In het noorden drijven rivieren de generatoren aan, en in het midden is het meeste vermogen nodig. Het vermogen stroomt dus naar het zuiden.

## Een rondleiding {#take-the-tour}

Druk op **Uitvoeren**. Hoe de query werkt, komt later wel. Deze zet alle stations (in België: onderstations) op een rij, met hun regio.

<cim-example src="svedala-substations.rq"></cim-example>

Het zijn er 56. De regio's heten zones: `ZON_NORR` is het noorden, `ZON_MITT` het midden en `ZON_SYDVÄST` het zuidwesten. De twee zones met `TYPNÄT` zijn typische regionale en lokale netten van 50 kV en 10 kV.

## Wie levert het vermogen, en wie neemt het af? {#who-makes-the-power-and-who-takes-it}

<cim-example src="power-balance.rq"></cim-example>

Deze query kan tellen én optellen. Hoe dat gaat, leer je [later](./count-and-add). Een negatief getal betekent dat er vermogen het net *in* gaat. De 33 machines leveren dus samen 9.073 MW. De 73 belastingen nemen 8.243 MW af, en 623 MW verlaat Svedala via zeven lijnen naar de buren.

Reken je het na, dan klopt het niet helemaal. Er ontbreekt ongeveer 208 MW. Waar is dat vermogen gebleven?

<cim-example src="svedala-losses.rq"></cim-example>

Die megawatts verwarmen de lucht rond de lijnen en transformatoren. Dat noemen we **netverliezen**. Daarmee is bijna alles verklaard, en heb je meteen je eerste plausibiliteitscontrole van een netmodel gedaan.

## Maak kennis met je thuisstation {#meet-your-home-substation}

Een net met 56 stations ken je niet zomaar uit je hoofd. Eén klein station wel. Onder aan de kaart, aan het einde van een dunne lijn, ligt Hammarvattnet:

<HammarvattnetDiagram />

Er komen twee lijnen van 50 kV binnen. Een transformator verlaagt de spanning naar 10 kV. Daar levert een kleine waterkrachtgenerator 4,2 MW. Een belasting neemt 0,75 MW af, en de rest gaat het net in.

We komen hier steeds weer terug: we zoeken de vermogensschakelaars, wandelen door het station, plannen er onderhoud en maken het tegen het einde zelfs stuk.

::: tip Probeer het zelf
Verander in de eerste query `ORDER BY DESC(?voltageLevels) ?substation` in `ORDER BY ?region ?substation`. Welke regio heeft de meeste stations?
:::

Volgende: [Objecten, klassen en associaties](./objects)
