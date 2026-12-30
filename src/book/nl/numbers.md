---
original: "78f89f1f7d92"
---

# Getallen die liegen

Wat is meer, 20 of 110? Vraag het een computer die denkt dat beide tekst zijn:

<cim-example src="text-or-number.rq"></cim-example>

Dit zijn de standaardspanningen van het net. De query sorteert op de tekst, en "110" komt voor "20", net als in een woordenboek.

## Waar de tekst vandaan komt {#where-the-text-comes-from}

CIMXML schrijft `<cim:BaseVoltage.nominalVoltage>110</…>`. Het zegt niet dat dit een getal is. Het type staat in het [woordenboek](./dictionary) van het profiel, en daar is het een spanning met een zwevendekommagetal als waarde. Een tool die CGMES kent, zoekt dat op. Een algemene RDF-tool doet dat niet, en dan wordt elke waarde tekst. De data van dit ene voorbeeld hebben we zonder de types geladen.

::: tip Probeer het zelf
Voeg `FILTER (?text > 100)` toe voor de laatste accolade. Alle rijen verdwijnen, zonder foutmelding, omdat je tekst en getal niet kunt vergelijken. Verander het in `FILTER (xsd:float(?text) > 100)`.
:::

Trouwens, sommige tools en bestanden schrijven `3.8E2` voor dit soort getallen. Dat is gewoon 380 in nette kleren.

## Het teken is een richting {#the-sign-is-a-direction}

`cim:SvPowerFlow.p` is positief als er vermogen uit het knooppunt het bedrijfsmiddel in gaat. Voor belastingen en machines geldt dezelfde afspraak. De belasting in Hammarvattnet neemt 0,75 MW af en heeft `p = 0.749655`. De generator daar levert 4,2 MW en heeft `p = -4.20678`. Lees het als "hoeveel neemt dit ding af van het knooppunt".

Je kunt dus de vermogensstromen optellen van alles wat met één knooppunt verbonden is, en de som is nul. Of bijna.

## Vraag zwevendekommagetallen nooit of ze gelijk zijn {#never-ask-floats-for-equality}

Zwevendekommagetallen zijn afgerond, en elk bestand wordt nog eens afgerond als iemand het schrijft. Een som die nul moet zijn, is vaak `0.0004`. Vergelijk met een tolerantie: schrijf `ABS(?sum) < 0.01` en niet `?sum = 0`. Bepaal de tolerantie samen met de mensen die het resultaat gebruiken.

Twee tools kunnen ook twee verschillende sommen geven, omdat de ene met meer cijfers optelt. Voor de verliezen van Svedala zegt de ene tool 207,553062 MW en de andere 207,55316 MW. In het controlecentrum merkt niemand dat. Heb je wel overal dezelfde cijfers nodig, schrijf dan `SUM(xsd:decimal(STR(?p)))`. Dat neemt elk getal precies zoals het er staat, en rekent met decimale getallen.

Kun je het effect zien? Een grenswaarde heeft in CGMES 3.0 twee waarden: `cim:CurrentLimit.normalValue` in EQ en `cim:CurrentLimit.value` in SSH. Op een warme dag kan de tweede lager zijn. Waar verschillen ze in Svedala?

<cim-example src="limit-values.rq"></cim-example>

Geen warme dag. De verschillen zitten in het laatste cijfer. Het lijkt erop dat iemand twee keer heeft afgerond, en op verschillende manieren.

## Is de lijn overbelast? {#is-the-line-overloaded}

Een grenswaarde in ampère heeft geen directe tegenhanger in de resultaten. SV heeft vermogen en spanning. Voor drie fasen geldt S = √3 · U · I. Standaard-SPARQL kent geen wortel, dus vergelijken we kwadraten:

<cim-example src="line-limits.rq"></cim-example>

Zo veel overbelaste lijnen! Kijk eerst naar de getallen voordat je het controlecentrum belt. De namen beginnen met `tatl` of `patl`. PATL is de belasting die een lijn permanent aankan, en TATL is een grenswaarde voor korte tijd, hier 600 seconden. Bijna alle overschrijdingen zijn van een TATL van precies 500 A.

::: tip Probeer het zelf
Is dat plausibel? Neem lijn CL13. Vervang alles na `WHERE` door dit:

```sparql
{
  GRAPH cgmes:model:EQ {
    ?l cim:OperationalLimit.OperationalLimitSet/cim:OperationalLimitSet.Terminal
        /cim:Terminal.ConductingEquipment/cim:IdentifiedObject.name ?name ;
      cim:IdentifiedObject.name ?limit .
    FILTER (?name = "CL13")
  }
  GRAPH cgmes:model:SSH { ?l cim:CurrentLimit.value ?ampere }
}
```
:::

Kan de lijn altijd 3.600 A aan, maar tien minuten lang niet meer dan 500 A? Dat kan niet kloppen, want voor korte tijd mag er juist *meer* stroom lopen. Heeft iemand de twee waarden verwisseld? Nee: elke stroomgrens voor korte tijd in Svedala is precies 500 A, bij 11 kV en bij 400 kV. 500 A lijkt dus een dummywaarde in de testdata, en met de lijn is niets mis.

Eén lijn blijft over die haar permanente grenswaarde overschrijdt: CL5. Daar is de grens 600 A.

*Bron: eenheden, tekens en grenswaarden uit de vocabulaires van CGMES 3.0 (IEC 61970-600-2).*

Volgende: [Transformatoren en spanningsregeling](./transformers)
