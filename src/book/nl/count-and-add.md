---
original: "7cae327d81e2"
---

# Tellen en optellen

Een lijst van 439 vermogensschakelaars beantwoordt weinig vragen. "Hoeveel zijn er open?" en "Hoeveel belasting heeft elke stad?" zijn betere vragen. Daarvoor moet een query rijen in groepen verdelen.

## Eén rij voor elke groep {#one-row-for-each-group}

Elke vermogensschakelaar heeft een stand in SSH. Laten we de open en de gesloten schakelaars tellen:

<cim-example src="breaker-states.rq"></cim-example>

Lees de query van binnen naar buiten:

1. Het patroon vindt 439 rijen, één voor elke vermogensschakelaar.
2. `BIND` berekent voor elke rij een nieuwe waarde en geeft die een naam. Hier maakt `IF` van `true` of `false` een woord.
3. `GROUP BY ?position` legt de rijen met hetzelfde woord bij elkaar.
4. `COUNT(?breaker)` telt de rijen van elke groep.

Na `GROUP BY` zijn alleen de groepen over. `SELECT` kan dus tonen waarop je groepeert, en resultaten die uit de groep zijn berekend. Een afzonderlijke vermogensschakelaar is niet meer zichtbaar.

::: tip Probeer het zelf
Voeg `?breaker` toe aan de regel met `SELECT`. De query stopt met een fout, want de groep "closed" (gesloten) heeft 375 vermogensschakelaars. Welke zou je willen zien?
:::

Naast `COUNT` zijn er `SUM`, `AVG`, `MIN` en `MAX`. Ze werken allemaal op dezelfde manier.

## Megawatts optellen {#add-the-megawatts}

Het vermogen van een belasting staat in SSH, en de weg naar haar station staat in EQ. Welke stations nemen meer dan 500 MW af?

<cim-example src="load-per-substation.rq"></cim-example>

Hällan heeft evenveel nodig als een grote stad. De rest van de lijst is veel kleiner.

Twee dingen zijn hier nieuw:

- **`HAVING`** is een filter voor groepen. `FILTER` kijkt naar één rij voordat de rijen zijn opgeteld, dus het kan de som niet kennen. `HAVING` kijkt daarna naar de groep.
- **`SUM(?p)`** telt de getallen van elke groep op. Dat werkt omdat de waarden in onze data getallen zijn, en geen tekst. De laatste cijfers kunnen in een andere tool anders zijn. [Getallen die liegen](./numbers#never-ask-floats-for-equality) vertelt waarom.

De query groepeert op `?s`, het station zelf, en ook op zijn naam. Als twee stations dezelfde naam hadden, zou de naam alleen ze bij elkaar optellen. Dat is geen theoretisch probleem, zoals je op de [volgende pagina](./identity) ziet.

::: tip Probeer het zelf
Vervang de regel met `HAVING` door `FILTER (?p > 100)`, en zet die in plaats daarvan voor de laatste accolade. Nu krijg je 19 stations. In Stupet telt de query alleen de grootste van twee belastingen mee. De vraag is een andere, en geen foutmelding vertelt je dat.
:::

## Tel het juiste {#count-the-right-thing}

Een som klopt alleen als elk ding er één keer in zit. Stel dat je de belasting wilt optellen, en ook vraagt naar de vermogensschakelaars van hetzelfde station. Dan krijgt elke belasting één rij *voor elke vermogensschakelaar*, en de som ontploft.

Kijk dus naar de rijen voordat je ze optelt. Haal `GROUP BY` en de som weg, en lees de eerste tien rijen. Komt een object twee keer voor? Dan vraagt de query te veel tegelijk.

Volgende: [Wie ben jij? Identiteit in CIM](./identity)
