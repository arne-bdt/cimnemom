---
original: "4ab36823e33f"
---

# Getallen die liegen

Wat is meer, 20 of 110? Vraag het een computer die denkt dat beide tekst zijn:

<cim-example src="text-or-number.rq"></cim-example>

Dit zijn de standaardspanningen van het net. De query sorteert op de tekst, en "110" komt voor "20", net als in een woordenboek.

## Waar de tekst vandaan komt {#where-the-text-comes-from}

CIMXML schrijft `<cim:BaseVoltage.nominalVoltage>110</…>`. Het zegt niet dat dit een getal is. Het type staat in het [woordenboek](./dictionary) van het profiel, en daar is het een spanning met een zwevendekommagetal als waarde. Een tool die CGMES kent, zoekt dat op. Een algemene RDF-tool doet dat niet, en ziet in elke waarde alleen tekst. Voor dit ene voorbeeld hebben we de data zonder types geladen.

::: tip Probeer het zelf
Voeg `FILTER (?text > 100)` toe vóór de laatste accolade. Alle rijen verdwijnen, zonder foutmelding, omdat je tekst niet met een getal kunt vergelijken. Verander het in `FILTER (xsd:float(?text) > 100)`.
:::

Sommige tools en bestanden schrijven 380 trouwens als `3.8E2`. Niet schrikken: dat is gewoon hetzelfde getal, maar dan in zijn nette pak.

## Het teken geeft de richting aan {#the-sign-is-a-direction}

`cim:SvPowerFlow.p` is positief als er vermogen van het knooppunt naar het bedrijfsmiddel stroomt. Voor belastingen en machines geldt dezelfde afspraak. De belasting in Hammarvattnet neemt 0,75 MW af en heeft `p = 0.749655`. De generator daar levert 4,2 MW en heeft `p = -4.20678`. Lees het als: hoeveel haalt dit ding uit het knooppunt?

Tel je de vermogensstromen op van alles wat aan één knooppunt hangt, dan kom je dus op nul uit. Nou ja, bijna.

## Test zwevendekommagetallen nooit op gelijkheid {#never-ask-floats-for-equality}

Zwevendekommagetallen zijn afgerond, en als iemand ze naar een bestand schrijft, gebeurt dat nog een keer. Een som die nul moet zijn, is dan vaak `0.0004`. Vergelijk met een tolerantie: schrijf `ABS(?sum) < 0.01` en niet `?sum = 0`. Bepaal de tolerantie samen met de mensen die het resultaat gebruiken.

Twee tools kunnen ook op verschillende sommen uitkomen, omdat de ene met meer cijfers rekent dan de andere. Voor de verliezen van Svedala zegt de ene tool 207,553062 MW en de andere 207,55316 MW. In een controlecentrum valt dat niemand op. Heb je wel overal dezelfde cijfers nodig, schrijf dan `SUM(xsd:decimal(STR(?p)))`. Dan telt elk getal mee precies zoals het er staat, en reken je met decimale getallen.

Kun je dat afronden ook zien? Een grenswaarde heeft in CGMES 3.0 twee waarden: `cim:CurrentLimit.normalValue` in EQ en `cim:CurrentLimit.value` in SSH. Op een warme dag kan de tweede lager zijn. Waar verschillen ze in Svedala?

<cim-example src="limit-values.rq"></cim-example>

Nee, een warme dag was het niet. De verschillen zitten in het laatste cijfer. Het lijkt erop dat iemand twee keer heeft afgerond, telkens op een andere manier.

## Is de lijn overbelast? {#is-the-line-overloaded}

Een grenswaarde staat in ampère, maar een stroom zoek je in de resultaten tevergeefs: SV bevat alleen vermogen en spanning. Gelukkig geldt voor drie fasen S = √3 · U · I. Standaard-SPARQL kan geen wortel trekken, dus vergelijken we kwadraten:

<cim-example src="line-limits.rq"></cim-example>

Wat een hoop overbelaste lijnen! Bel nog niet meteen het controlecentrum, en kijk eerst eens goed naar de getallen. De namen beginnen met `tatl` of `patl`. PATL is de stroom die een lijn permanent aankan, en TATL is een grenswaarde voor korte tijd, hier 600 seconden. Bijna alle overschrijdingen zijn van een TATL van precies 500 A.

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

De lijn kan permanent 3.600 A aan, maar tien minuten lang slechts 500 A? Dat kan niet kloppen, want voor korte tijd mag er juist *meer* stroom lopen. Heeft iemand de twee waarden verwisseld? Nee: elke stroomgrens voor korte tijd in Svedala is precies 500 A, zowel bij 11 kV als bij 400 kV. 500 A lijkt dus een dummywaarde in de testdata, en met de lijn is niets mis.

Er blijft één lijn over die haar permanente grenswaarde echt overschrijdt: CL5. Daar is de grens 600 A.

*Bron: eenheden, tekens en grenswaarden uit de vocabulaires van CGMES 3.0 (IEC 61970-600-2).*

Volgende: [Transformatoren en spanningsregeling](./transformers)
