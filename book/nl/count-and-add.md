---
original: "bd47fe8c70f9"
---

# Tellen en optellen

Een lijst van 439 vermogensschakelaars zegt niet zoveel. Interessanter is: "Hoeveel staan er open?" Of: "Hoeveel vermogen vraagt elke stad?" Daarvoor moet een query rijen in groepen verdelen.

## Eén rij voor elke groep {#one-row-for-each-group}

Elke vermogensschakelaar heeft een stand in SSH. Laten we de open en de gesloten schakelaars tellen:

<cim-example src="breaker-states.rq"></cim-example>

Lees de query van binnen naar buiten:

1. Het patroon vindt 439 rijen, één voor elke vermogensschakelaar.
2. `BIND` berekent voor elke rij een nieuwe waarde en geeft die een naam. Hier maakt `IF` van `true` of `false` een woord.
3. `GROUP BY ?position` legt de rijen met hetzelfde woord bij elkaar.
4. `COUNT(?breaker)` telt de rijen van elke groep.

Na `GROUP BY` zijn er alleen nog groepen over. `SELECT` kan dus alleen tonen waarop je groepeert, en wat je uit de groep berekent. De afzonderlijke vermogensschakelaars zie je niet meer.

::: tip Probeer het zelf
Voeg `?breaker` toe aan de regel met `SELECT`. De query stopt met een fout, want in de groep "closed" (gesloten) zitten 375 vermogensschakelaars. Welke daarvan had je willen zien?
:::

Naast `COUNT` zijn er `SUM`, `AVG`, `MIN` en `MAX`. Die werken allemaal op dezelfde manier.

## Megawatts optellen {#add-the-megawatts}

Het vermogen van een belasting staat in SSH, en de weg naar haar station staat in EQ. Welke stations nemen meer dan 500 MW af?

<cim-example src="load-per-substation.rq"></cim-example>

Hällan heeft evenveel nodig als een grote stad. De rest van de lijst blijft daar ver onder.

Twee dingen zijn hier nieuw:

- **`HAVING`** is een filter voor groepen. `FILTER` bekijkt elke rij apart, nog vóór het optellen, en kan de som dus niet kennen. `HAVING` komt daarna en bekijkt de hele groep.
- **`SUM(?p)`** telt de getallen van elke groep op. Dat werkt omdat de waarden in onze data getallen zijn en geen tekst. In een andere tool kunnen de laatste cijfers afwijken. Waarom, lees je in [Getallen die liegen](./numbers#never-ask-floats-for-equality).

De query groepeert op `?s`, het station zelf, en ook op zijn naam. Zou je alleen op naam groeperen, dan gooi je twee stations met dezelfde naam op één hoop. Dat is geen theoretisch probleem, zoals je op de [volgende pagina](./identity) ziet.

::: tip Probeer het zelf
Haal de regel met `HAVING` weg, en zet `FILTER (?p > 100)` vóór de laatste accolade. Nu krijg je 19 stations. In Stupet telt de query alleen de grootste van twee belastingen mee. Je stelt nu een andere vraag, en geen foutmelding die je dat vertelt.
:::

## Tel wat je wilt tellen {#count-the-right-thing}

Een som klopt alleen als alles er precies één keer in zit. Stel dat je de belasting wilt optellen, en ook vraagt naar de vermogensschakelaars van hetzelfde station. Dan krijgt elke belasting één rij *voor elke vermogensschakelaar*, en rijst de som de pan uit.

Kijk dus naar de rijen voordat je ze optelt. Haal `GROUP BY` en de som weg en lees de eerste tien rijen. Komt een object twee keer voor? Dan vraagt de query te veel tegelijk.

Volgende: [Wie ben jij? Identiteit in CIM](./identity)
