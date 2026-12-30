---
original: "d5e91c9f4857"
---

# Is de schakelaar open?

Een eenvoudige vraag. CGMES heeft er drie antwoorden op.

| Eigenschap | Profiel | Betekenis |
|---|---|---|
| `cim:Switch.normalOpen` | EQ | De stand op een normale dag |
| `cim:Switch.open` | SSH | De stand die we voor dit moment aannemen |
| `cim:SvSwitch.open` | SV | De stand in het berekende resultaat |

We gaan naar Storfors in het noorden, waar een grote waterkrachtgenerator twee lijnen voedt.

<StorforsDiagram />

Dit zijn de drie antwoorden voor elke schakelaar:

<cim-example src="three-positions.rq"></cim-example>

## Speel voor detective {#read-it-like-a-detective}

Vier schakelaars zijn open. Zoek ze op in het schema: samen versperren ze elke weg naar de onderste rail, C130. Die rail is dus afgescheiden. Er is niets stuk. Het station kan op één rail draaien, en de andere is vrij, misschien voor onderhoud.

De normale stand van deze vier is *gesloten*. Lees je alleen `normalOpen`, dan denk je dat beide rails in bedrijf zijn.

De berekende stand komt overal overeen met de aangenomen stand. Dat hoort ook zo. Een berekening gaat uit van de aangenomen standen, en een verschil vraagt om een goede verklaring.

::: tip Probeer het zelf
Verander `"STORFORS_1_AT131"` in `"HAMMARVATT_5_ST3"`. In welke stand staan de schakelaars in ons thuisstation?
:::

## Een normale dag? {#a-normal-day}

Zit er in Svedala een bedoeling achter dat verschil tussen normaal en nu? Tel de combinaties:

<cim-example src="normal-positions.rq"></cim-example>

Normaal staat er geen enkele schakelaar open, maar nu zijn het er 432. In een echt net staan sommige schakelaars jarenlang open, en dan hoort hun normale stand dat te zeggen. Hier heeft waarschijnlijk nooit iemand goed naar de waarde gekeken, en is er gewoon overal `false` ingevuld. De data is geldig, je wordt er alleen niet veel wijzer van.

Maak er een reflex van: tel de waarden van een eigenschap voordat je erop vertrouwt.

## Wat een ontbrekende waarde doet {#what-a-missing-value-does}

In Svedala heeft elke schakelaar alle drie de waarden. Reken er niet op dat jouw data ook zo netjes is. Ontbreekt een stand, dan betekent dat niet "gesloten" en ook niet "open". Het betekent dat niemand het ons heeft verteld.

Het is verleidelijk om het gat op te vullen:

```sparql
BIND (COALESCE(?assumed, ?normal) AS ?position)
```

`COALESCE` neemt de eerste waarde die bestaat. De regel is kort en praktisch, maar verbergt het probleem: een aanname ziet er nu uit als een feit. Moet je toch een standaardwaarde gebruiken, voeg dan een kolom toe waarin dat staat.

Ook filters hebben een valkuil. Bij `FILTER (?assumed != true)` verdwijnen de rijen zonder waarde. Een vergelijking met een ontbrekende waarde is namelijk niet waar en ook niet onwaar, maar een fout, en dan gooit `FILTER` de rij weg. Zoek je juist de ontbrekende waarden, vraag er dan naar: `FILTER (!BOUND(?assumed))`.

## Meer valkuilen {#more-traps}

- `cim:SvSwitch` is geen schakelaar. Het is een apart object dat met `cim:SvSwitch.Switch` naar een schakelaar verwijst.
- `cim:ACDCTerminal.connected` klinkt ook als een schakelstand. Het vocabulaire van CGMES zegt dat je het niet mag gebruiken om te bepalen of een schakelaar geleidt.
- `cim:Equipment.inService false` betekent dat berekeningen het bedrijfsmiddel behandelen alsof het niet in het model zit, hoe de schakelaar ook staat. In Svedala geldt dat voor 46 gesloten schakelaars. Onthoud ze voor de volgende pagina.

*Bron: beschrijvingen in de vocabulaires van CGMES 3.0 voor Core Equipment, Steady State Hypothesis en State Variables (IEC 61970-600-2).*

Volgende: [Loop door het net](./topology)
