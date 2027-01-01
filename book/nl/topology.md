---
original: "cf50081307d3"
---

# Loop door het net

Je kent [terminals en knooppunten](./terminals). Eén stap van knooppunt naar knooppunt bestaat uit vier sprongen: terug naar de terminal, door naar het bedrijfsmiddel, terug naar zijn andere terminal, door naar het volgende knooppunt. De `^` betekent "tegen de pijl in".

Dit is één stap vanaf A130, de hoofdrail van [Storfors](./switch-state):

<cim-example src="one-step.rq"></cim-example>

Zet nu een ster achter de stap, en loop zo ver als je kunt. We beginnen bij de generator:

<cim-example src="walk-the-grid.rq"></cim-example>

Eén property path, en we bereiken alle 13 knooppunten van het station. Dat lukt binnen één graaf, omdat terminals, bedrijfsmiddelen en knooppunten allemaal in EQ staan. Een pad [kan zijn graaf niet verlaten](./profiles#folders-or-one-pile).

Te mooi om waar te zijn? Ja. Op de lijst staat ook `AT131_C130_STORF`, de rail die [afgescheiden](./switch-state) is. We zijn dwars door open schakelaars gelopen. Een property path kijkt alleen naar de pijlen. Het kan niet halverwege stoppen en naar een schakelstand vragen.

::: warning Slechts één station
Dit voorbeeld gebruikt een bestand met alleen het station Storfors. In heel Svedala komt de wandeling langs 1.192 knooppunten, en de kleine engine op deze pagina is dan niet op tijd klaar.
:::

## Van verbindingsknooppunt naar topologisch knooppunt {#from-nodes-to-buses}

De tool die wel op de schakelstanden let, heet een topologieprocessor. Die neemt de verbindingsknooppunten van EQ en de schakelstanden van SSH, en plakt knooppunten aan elkaar waar een gesloten schakelaar ze verbindt. Elke groep die zo ontstaat, is een `cim:TopologicalNode`, een topologisch knooppunt. In een loadflow heet dat gewoon een knooppunt, of met het Engelse woord een *bus*. Het resultaat is het TP-profiel. (Er zijn ook modellen die anders werken. Die komen aan het einde van deze pagina aan bod.)

<cim-example src="nodes-and-buses.rq"></cim-example>

Deze query kijkt alleen naar het 135 kV-niveau. De twaalf verbindingsknooppunten daarvan zijn twee topologische knooppunten geworden. Op het eerste staat 143,3 kV. Het tweede is de rail C130, helemaal alleen en zonder spanning.

<BusFinder />

EQ blijft hetzelfde als iemand een schakelaar bedient. TP niet. Gebruik de topologie van 10.30 uur nooit voor de toestand van 11.30 uur.

## Controleer de topologieprocessor {#check-the-topology-processor}

We kunnen zijn werk testen. De twee kanten van een gesloten schakelaar moeten op hetzelfde topologische knooppunt zitten. De twee kanten van een open schakelaar zitten meestal op verschillende.

<cim-example src="switch-between-buses.rq"></cim-example>

Perfect: als `?open` waar is, is `?sameBus` onwaar, en andersom.

En in de rest van het net? Laten we gesloten schakelaars zoeken tussen twee verschillende topologische knooppunten. Die zouden er niet mogen zijn.

<cim-example src="switch-contradictions.rq"></cim-example>

Zevenenveertig! Is de topologie van Svedala fout? Kijk naar de tweede kolom. Op één na zijn ze allemaal *buiten bedrijf*. Een berekening moet zo'n schakelaar negeren, dus hij verbindt niets. De topologieprocessor had gelijk, en onze regel was te simpel.

Er blijft één verdachte over: `FT41_SVC-S(1)`. Die is in bedrijf en gesloten, en heeft toch twee topologische knooppunten. Het antwoord zit in nog één eigenschap.

::: tip Probeer het zelf
Voeg `cim:Switch.retained ?retained ;` toe na `?s cim:Switch.normalOpen ?normal ;` en voeg `?retained` toe aan de regel met `SELECT`. Slechts één schakelaar zegt `true`. Raad eens welke.
:::

Een **behouden** schakelaar (retained switch) blijft zichtbaar in de berekening, dus hij krijgt twee topologische knooppunten, ook als hij gesloten is. Zaak gesloten. Een controle die iets vindt, heeft niet altijd gelijk. Maar je leert er wel altijd iets van: over de data, of over de controle zelf.

## Twee soorten modellen {#two-kinds-of-model}

Modellen met verbindingsknooppunten en schakelaars heten node-breaker-modellen. Andere modellen hebben geen verbindingsknooppunten, en hooguit de behouden schakelaars zitten er nog in. Daar verwijzen de terminals rechtstreeks naar topologische knooppunten. Zulke modellen heten bus-branch-modellen. Bij die modellen is TP geen resultaat: niemand kan het berekenen, dus iemand moet het bijhouden, net als EQ. Je kunt uit een node-breaker-model een bus-branch-model berekenen. Terug kan niet, want de schakelaars zijn weg.

*Bronnen: beschrijvingen in de vocabulaires van CGMES 3.0; ENTSO-E Quality of CGMES Datasets and Calculations, versie 4.1.4, voor de regels over schakelaars en topologische knooppunten.*

Volgende: [Getallen die liegen](./numbers)
