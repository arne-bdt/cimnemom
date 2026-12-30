---
original: "87db06a33f04"
---

# Generatoren en hun spanning

Een generator doet twee dingen. Hij levert megawatts, en hij houdt de spanning op zijn aansluitpunt op peil. CIM beschrijft die twee taken met verschillende objecten, en een derde object zegt wat de streefwaarde is.

## Eén generator, twee objecten {#one-generator-two-objects}

| Object | Geeft antwoord op | Voorbeeld van een waarde |
|---|---|---|
| `cim:GeneratingUnit` (productie-eenheid) | Waar komt het vermogen vandaan, en hoeveel is er mogelijk? | `maxOperatingP` |
| `cim:SynchronousMachine` (synchrone machine) | Wat is er met het net verbonden? Deze heeft de terminal. | `ratedS`, `minQ`, `maxQ` |

Er is één klasse van eenheden voor elke bron: waterkracht, thermisch, kernenergie, wind en zon. Eén eenheid kan meer dan één machine hebben. Daarom zijn de twee gescheiden.

Dit zijn de machines van Svedala die in bedrijf zijn:

<cim-example src="generating-units.rq"></cim-example>

Eén machine heeft geen eenheid. Is dat een fout? Nee. `DALBO_G1` heeft het type `condenser`, een synchrone compensator: die draait zonder turbine, levert geen megawatts en helpt alleen bij de spanning. Zoek je generatoren alleen via hun eenheden, dan mis je hem.

## Wie houdt de spanning op peil? {#who-holds-the-voltage}

De machine doet het werk, maar de streefwaarde staat in een eigen object, de `cim:RegulatingControl` (regeling):

```
machine ──► regeling ──────────────► terminal
            streefwaarde 18,7 kV     hier meten we
```

De pijlen zijn associaties. Meerdere machines kunnen dus één regeling delen, en de terminal kan op een andere plaats zitten dan de machine. Dit zijn de twee machines van Norrsele:

<cim-example src="machine-controls.rq"></cim-example>

Er zijn twee aan/uit-waarden voor één functie, allebei in SSH. `?takesPart` is `cim:RegulatingCondEq.controlEnabled`: doet deze machine mee? `?enabled` is `cim:RegulatingControl.enabled`: staat de regeling überhaupt aan? Een machine regelt de spanning alleen als **beide** waar zijn. De regeling van `NORRSELE_G2` staat uit, hoewel de machine "waar" zegt. Een programma dat maar een van de twee leest, heeft het mis.

## Een streefwaarde is maar een wens {#a-target-is-only-a-wish}

Een machine houdt de spanning op peil met blindvermogen. Om de spanning te verhogen, levert ze er meer van. Om de spanning te verlagen, neemt ze er wat van op uit het net. Beide hebben een grens, `maxQ` en `minQ`. Wat zegt de berekening?

<cim-example src="reactive-limits.rq"></cim-example>

Vergelijk `?supplied` (geleverd) met `?minQ`:

- **Goed ("good"), 14 machines.** Ze zitten tussen hun grenzen en hebben precies de streefwaarde van de spanning.
- **Te hoog ("too high"), 14 machines.** Elk daarvan zit op haar ondergrens. Ze kan niet meer blindvermogen opnemen, en sommige machines mogen helemaal niets opnemen. Dus blijft de spanning te hoog. Dat past bij de [zeer hoge spanningen](./power-flow#start-with-the-voltages) van het 400 kV-net.
- **Te laag ("too low"), 5 machines.** Ook die zitten op hun ondergrens, en dat is niet logisch. Hun spanning is te laag, dus ze zouden meer moeten leveren, en daar hebben ze veel ruimte voor. De berekening accepteerde een toestand waarin een echte regelaar niet zou blijven.

Geen van deze rijen is een ongeldige waarde. Je ziet het probleem pas als je streefwaarde, resultaat en grens naast elkaar zet.

::: warning Let op het teken
SSH en SV tellen blindvermogen als [vermogensstroom het bedrijfsmiddel in](./numbers#the-sign-is-a-direction). De grenzen tellen andersom, als vermogen dat de machine levert. Daarom draait de query het teken van `q` om voordat je vergelijkt.
:::

::: tip Probeer het zelf
Schrijf in het SSH-deel `?control cim:RegulatingControl.enabled false .` onder de regel met `inService`. Er blijft één machine over. Ze heeft nog steeds precies haar streefwaarde, hoewel haar regeling uit staat. Heeft het programma dat dit resultaat berekende, naar beide aan/uit-waarden gekeken?
:::

## Valkuilen {#traps}

- **Kijk eerst naar `inService`.** Zes machines zijn buiten bedrijf. Vijf daarvan hebben een streefwaarde van 0,001 kV, en twee hebben nog een vermogen in SSH, samen 400 MW. Tel je de productie op zonder deze controle, dan tel je vermogen mee dat niemand levert.
- **Een dode band hoort alleen bij trappen.** Is `cim:RegulatingControl.discrete` onwaar, zoals bij alle machines hier, negeer dan `targetDeadband`. [Trappenschakelaars](./transformers#who-controls-the-voltage) hebben hem wel nodig.
- **Een injectie is geen generator.** De objecten van het type `cim:EquivalentInjection` aan de [grens](./assembly) vervangen de buren. In Svedala hebben ze een vast vermogen en regelen ze geen spanning.

*Bronnen: beschrijvingen in de vocabulaires van CGMES 3.0 uit de [ENTSO-E Application Profiles Library](https://github.com/entsoe/CGMES-AP) (IEC 61970-600-2), en de regels daarvan voor het teken van de blindvermogensgrenzen. ENTSO-E Quality of CGMES Datasets and Calculations, versie 4.1.4, over de twee aan/uit-waarden van een regeling.*

Volgende: [Een loadflowresultaat lezen](./power-flow)
