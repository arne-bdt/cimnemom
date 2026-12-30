---
original: "9c3dce452b9c"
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

## Lees het als een detective {#read-it-like-a-detective}

Vier schakelaars zijn open. Kijk waar ze in het schema zitten: ze zitten in alle wegen naar de onderste rail, C130. Die rail is dus afgescheiden. Er is niets stuk. Het station kan met één rail in bedrijf blijven, en de andere is vrij, misschien voor onderhoud.

De normale stand van deze vier is *gesloten*. Lees je alleen `normalOpen`, dan denk je dat beide rails in bedrijf zijn.

De berekende stand komt overal overeen met de aangenomen stand. Dat hoort ook zo. Een berekening begint met de aangenomen standen, en voor een verschil is een goede verklaring nodig.

::: tip Probeer het zelf
Verander `"STORFORS_1_AT131"` in `"HAMMARVATT_5_ST3"`. In welke stand staan de schakelaars in ons thuisstation?
:::

## Een normale dag? {#a-normal-day}

Gebruikt Svedala dit verschil tussen normaal en nu met opzet? Tel de combinaties:

<cim-example src="normal-positions.rq"></cim-example>

Geen enkele schakelaar is normaal open, maar 432 zijn er nu open. In een echt net staan sommige schakelaars jarenlang open, en dan hoort hun normale stand dat te zeggen. Hier heeft waarschijnlijk iemand de waarde nooit zorgvuldig ingevuld, maar gewoon overal `false` geschreven. De data is geldig. Je kunt er alleen niet veel uit leren.

Dat is een nuttige reflex: tel de waarden van een eigenschap voordat je haar vertrouwt.

## Wat een ontbrekende waarde doet {#what-a-missing-value-does}

In Svedala heeft elke schakelaar alle drie de waarden. Jouw data zal niet zo vriendelijk zijn. Ontbreekt een stand, dan betekent dat niet gesloten. Het betekent ook niet open. Het betekent dat niemand het ons heeft verteld.

Het is verleidelijk om het gat op te vullen:

```sparql
BIND (COALESCE(?assumed, ?normal) AS ?position)
```

`COALESCE` neemt de eerste waarde die bestaat. De regel is kort en praktisch, en hij verbergt het probleem. Een aanname ziet er nu uit als een feit. Moet je toch een standaardwaarde gebruiken, voeg dan een kolom toe die dat zegt.

Ook filters hebben een valkuil. `FILTER (?assumed != true)` laat de rijen zonder waarde niet staan. Een vergelijking met een ontbrekende waarde is niet waar en niet onwaar. Ze is een fout, en `FILTER` gooit de rij weg. Zoek je ontbrekende waarden, vraag er dan naar: `FILTER (!BOUND(?assumed))`.

## Meer valkuilen {#more-traps}

- `cim:SvSwitch` is geen schakelaar. Het is een apart object dat met `cim:SvSwitch.Switch` naar een schakelaar verwijst.
- `cim:ACDCTerminal.connected` klinkt ook als een schakelstand. Het vocabulaire van CGMES zegt dat je het niet mag gebruiken om te bepalen of een schakelaar geleidt.
- `cim:Equipment.inService false` betekent dat berekeningen het bedrijfsmiddel behandelen alsof het niet in het model zit, hoe de schakelaar ook staat. In Svedala geldt dat voor 46 gesloten schakelaars. Onthoud ze voor de volgende pagina.

*Bron: beschrijvingen in de vocabulaires van CGMES 3.0 voor Core Equipment, Steady State Hypothesis en State Variables (IEC 61970-600-2).*

Volgende: [Loop door het net](./topology)
