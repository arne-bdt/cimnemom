---
original: "739a04a71050"
---

# Een loadflowresultaat lezen

Je weet wat er gebouwd is, en je weet welke schakelaars gesloten zijn. Waar gaat het vermogen heen? Niemand vertelt de lijnen hoeveel ze moeten transporteren. Dat bepaalt de natuurkunde, en met een **loadflowberekening** (power flow) reken je uit wat er gebeurt.

## Wat erin gaat, en wat eruit komt {#what-goes-in-what-comes-out}

Een loadflow rekent het net door voor één moment, in een stationaire toestand. Daar zijn drie dingen voor nodig:

| Invoer | Geeft antwoord op | Voorbeeld |
|---|---|---|
| EQ | Wat is er? | De weerstand van een lijn |
| SSH | Wat nemen we aan? | De belasting van een stad, de productie van een generator, de stand van een schakelaar |
| TP | Wat vormt samen één topologisch knooppunt? | Een [topologieprocessor](./topology#from-nodes-to-buses) leidt dat af uit de schakelaars. Veel tools doen dat als hun eerste stap. |

De onbekenden zijn de spanningen: voor elk knooppunt een grootte en een hoek. Zodra je die kent, kun je elke vermogensstroom met een formule berekenen. Het resultaat komt in het SV-profiel. Voor Svedala zitten daar deze objecten in:

| Klasse | Objecten | Betekenis |
|---|---|---|
| `cim:SvVoltage` | 118 | Grootte (kV) en hoek (graden) van de spanning op een topologisch knooppunt |
| `cim:SvPowerFlow` | 2.409 | Werkzaam vermogen (MW, in België: actief vermogen) en blindvermogen (Mvar, in België ook: reactief vermogen) op een terminal |
| `cim:SvTapStep` | 11 | De stand van de trappenschakelaar van een transformator |
| `cim:SvShuntCompensatorSections` | 46 | Hoeveel secties van een compensatiemiddel zijn ingeschakeld |
| `cim:SvSwitch` | 1.470 | De [stand van een schakelaar](./switch-state) in de berekening |
| `cim:SvStatus` | 1.916 | Geldt dit bedrijfsmiddel in de berekening als in bedrijf? |
| `cim:TopologicalIsland` | 2 | Knooppunten die met elkaar verbonden zijn |

Geen daarvan heeft een naam waar je iets aan hebt. Een SV-object is een plakbriefje op iets uit EQ of TP. Zonder die profielen is het alleen een getal.

## Begin met de spanningen {#start-with-the-voltages}

Dit zijn de tien hoogste spanningen van het 400 kV-net. De laatste kolom vergelijkt ze met de nominale spanning:

<cim-example src="power-flow-voltages.rq"></cim-example>

454 kV! In het grootste deel van Europa eindigt het gebruikelijke bereik voor een 400 kV-net bij 105%, en dat is 420 kV. Met de berekening is wiskundig dus niets mis, met het net wel. Gelukkig is dit testdata: er is geen apparatuur gesneuveld.

::: tip Probeer het zelf
Verander `DESC(?percent)` in `?percent`, en haal de regel met `FILTER` weg. Nu zie je de laagste spanningen van alle knooppunten. De laagste is 96,2%.
:::

De hoek spreekt minder tot de verbeelding, maar vertelt meer over de vermogensstroom. Werkzaam vermogen gaat meestal van het knooppunt met de grotere hoek naar het knooppunt met de kleinere. Denk aan water dat een helling af stroomt. Alleen het *verschil* heeft betekenis. Iemand moet dus vastleggen waar het nulpunt ligt.

## Eilanden, en waar het nulpunt ligt {#islands-and-the-bus-where-zero-is}

Een topologisch eiland is een groep knooppunten die met elkaar verbonden zijn. Elk eiland heeft één knooppunt als hoekreferentie, `cim:TopologicalIsland.AngleRefTopologicalNode`. Deze query begint met alle topologische knooppunten van TP en zoekt hun eilanden:

<cim-example src="power-flow-islands.rq"></cim-example>

Lees de tabel van onder naar boven:

- `Island_002` heeft twee knooppunten. Het is de grensverbinding `TieLine_SD_BO3`, die vanaf de andere kant van de grens onder spanning staat. Het uiteinde in Svedala is niet met de rest van het net verbonden.
- `Island_001` is het hoofdnet, met 116 knooppunten.
- De eerste rij heeft geen eiland. Deze 119 knooppunten hebben geen spanning, en een daarvan is de eenzame [rail C130](./topology#from-nodes-to-buses) in Storfors.

Een ontbrekende spanning betekent niet 0 kV. Ze betekent alleen dat de berekening niets over dit knooppunt zegt. Vul dat gat dus niet op met een nul.

## Iemand moet voor het verschil opdraaien {#somebody-must-pay-the-difference}

Zolang de berekening niet klaar is, kent niemand de verliezen. Niemand kan dus vooraf zeggen hoeveel alle generatoren samen moeten leveren. De gebruikelijke truc: één plaats hoeft zich niet aan de aangenomen waarde te houden en vangt het verschil op. Die plaats heet de **swingbus**, of de **slack**. Sommige tools verdelen het verschil over meerdere generatoren.

We vinden de slack als we de aanname in SSH vergelijken met het resultaat in SV:

<cim-example src="power-flow-slack.rq"></cim-example>

Er wijkt maar één machine af. `HÄLLAN_G1` zou volgens de aanname 493 MW leveren, maar levert in het resultaat nog maar 94 MW. (Waarom staat er een minteken? Zie de volgende paragraaf.) Het knooppunt van deze machine is ook de hoekreferentie, met precies 0 graden. De twee taken gaan vaak samen, maar ze zijn niet hetzelfde: de ene gaat over megawatts, de andere over hoeken.

Kijk nu eens hoe groot het verschil is. De slack is 399 MW verschoven, terwijl alle andere machines op hun waarde bleven. De aannames pasten dus niet bij elkaar: er zat 399 MW te veel productie in, en dan zijn de verliezen al meegerekend. Een grote slack is een goede reden om nog eens naar de invoer te kijken.

## Welke kant stroomt het op? {#which-way-does-it-flow}

`cim:SvPowerFlow.p` hoort bij een terminal, en [het teken geeft de richting aan](./numbers#the-sign-is-a-direction). Positief betekent: van het knooppunt het bedrijfsmiddel in. Een belasting is dus positief en een generator negatief. Een lijn heeft twee terminals en dus ook twee waarden:

<cim-example src="power-flow-line-ends.rq"></cim-example>

Aan uiteinde 1 haalt lijn CL1 491,567 MW uit het knooppunt. Aan uiteinde 2 staat −480,449 MW, dus daar geeft de lijn vermogen terug. Het vermogen stroomt van uiteinde 1 naar uiteinde 2, van 14,3 naar 2,6 graden. Keurig bergafwaarts.

In FL11 stroomt het vermogen van uiteinde 2 naar uiteinde 1. De nummers van de uiteinden zeggen niets over de richting, alleen het teken doet dat.

**Tel de twee waarden op** en je hebt de verliezen:

- CL1: 491,567 − 480,449 = 11,118 MW
- FL11: 410,045 − 391,892 = 18,153 MW

<DownhillLine />

Daar wordt de buitenlucht een beetje warmer van. Bij werkzaam vermogen mag de som niet negatief zijn, want een lijn produceert geen energie. Doe je hetzelfde met de laatste kolom, dan krijg je voor CL1 −50 Mvar. Dat is geen fout. Een lange lijn werkt ook als condensator. Zolang er minder door de lijn gaat dan haar natuurlijk vermogen, levert ze blindvermogen. Bij 400 kV kan dat tot enkele honderden megawatts zo zijn.

Met een recept uit het [kookboek](./cookbook#which-lines-lose-the-most) vind je de lijnen met de grootste verliezen. De som voor het hele net zag je al in [Maak kennis met Svedala](./meet-svedala#who-makes-the-power-and-who-takes-it): 208 MW.

## Hoe vol zit een lijn? {#how-full-is-a-line}

Voor de belastingsgraad heb je een stroom en een grenswaarde nodig. In SV staat geen stroom, dus die bereken je uit vermogen en spanning, zoals in [Getallen die liegen](./numbers#is-the-line-overloaded). Daarna deel je hem door de permanente grenswaarde. Aan elk uiteinde van een lijn loopt een andere stroom, en de grootste telt.

<cim-example src="power-flow-loading.rq"></cim-example>

SPARQL kan geen wortel trekken, dus de laatste kolom is het *kwadraat* van de belastingsgraad. Een waarde boven 1 is een overbelasting. De wortel van 1,183 is 1,09: CL5 zit op 109% van haar grenswaarde. De volgende lijn heeft 0,514, en dat is 72%.

::: tip Probeer het zelf
Verander `MAX(?square)` in `MIN(?square)` in de regel met `SELECT` en in de regel met `ORDER BY`. Nu telt het uiteinde met de kleinste stroom. Hoe ziet CL5 er van daaruit uit?
:::

## Is de berekening geconvergeerd? {#did-it-converge}

Een formule waar de spanningen zo uit rollen, bestaat niet. Een tool begint met een schatting, kijkt naar de restfout op elk knooppunt, verbetert de schatting, en begint opnieuw. Ligt de restfout op elk knooppunt onder een kleine tolerantie, dan is de berekening **geconvergeerd**. Er is een oplossing.

Soms wordt de restfout niet kleiner. Dan *divergeert* de berekening, en heb je geen bruikbaar resultaat. Veelvoorkomende oorzaken:

- Het net kan het aangenomen vermogen niet transporteren. Dan heb je echt iets over het net ontdekt.
- Een invoerwaarde is fout: een belasting in kW in plaats van MW, of een weerstand waarbij de komma is weggevallen.
- Een eiland heeft geen generator die de spanning regelt.
- De eerste schatting zat er te ver naast. Een andere startwaarde kan helpen.

Wat zie je daarvan in de data? Misschien helemaal geen SV-model, of spanningen voor maar een deel van de eilanden. `cim:SvStatus.inService` beantwoordt de vraag niet. Volgens de beschrijving kan een bedrijfsmiddel namelijk in bedrijf zijn, ook al heeft niemand het eiland doorgerekend waar het bij hoort. Tel dus de spanningen, zoals in het voorbeeld met de eilanden.

En andersom: geconvergeerd is nog niet goed. In het resultaat van Svedala zitten een spanning van 454 kV en een overbelaste lijn. De berekening vindt het allebei prima.

## Wat als een lijn uitvalt? {#what-if-a-line-fails}

Ook een net zonder overbelasting kan in gevaar zijn. Stel je twee transformatoren naast elkaar voor, elk op 70% van zijn grenswaarde. Een van de twee valt uit. Zijn vermogen verdwijnt niet, maar neemt de andere weg, en de tweede transformator zit opeens op ongeveer 140%. Schakelt de beveiliging ook die uit, dan krijgt het volgende netelement het nog zwaarder te verduren. Zo beginnen grote black-outs.

Een netbeheerder stelt daarom na elke loadflow een tweede vraag: *overleeft het net de uitval van elk afzonderlijk netelement?* Dat is het **N-1-criterium**: van de N elementen valt er één weg. Europese regels maken er een dagelijkse plicht van voor de transmissiesysteembeheerders.

Hier helpt geen slimme truc met de data. Een tool haalt één element weg, berekent de loadflow opnieuw, vergelijkt het resultaat met de grenswaarden, en zet het element terug. Dan doet hij hetzelfde met het volgende. Voor een net met 9.000 elementen zijn dat 9.000 loadflows.

Drie uitkomsten zijn slecht nieuws:

- **Een overbelasting, of een te hoge of te lage spanning** ergens anders in het net.
- **Een deel van het net zonder voeding**, omdat het element de enige verbinding was.
- **Helemaal geen oplossing.** De berekening divergeert, en misschien houdt het echte net het dan ook niet. Bekijk zo'n geval het eerst.

Hier komt een grenswaarde voor korte tijd van pas. Kan de tweede transformator tien minuten lang 140% aan, dan heeft de bedrijfsvoering tien minuten om in te grijpen. Daarom heeft een grenswaarde in EQ een type met een [duur](./numbers#is-the-line-overloaded).

[Werken met cimnemom](./work-with-cimnemom#calculate-a-power-flow) laat een server zien die deze berekeningen doet.

## Een resultaat heeft een houdbaarheidsdatum {#a-result-has-an-expiry-date}

Een SV-model beantwoordt één vraag: wat gebeurt er met *precies deze* EQ, SSH en TP? Zijn [header](./model-header#follow-the-chain) noemt het TP-model dat het nodig heeft, en dat leidt naar de SSH en de EQ.

Nu verandert iemand één belasting in SSH. Het SV-bestand is nog steeds geldig en heeft nog steeds een datum. Maar het beschrijft een net dat niemand meer aanneemt. Elke spanning kan anders zijn, ook ver weg van de wijziging. Is er een schakelaar omgezet, dan kunnen ook de topologische knooppunten veranderen, en plakken sommige briefjes van SV nergens meer op.

Daarom gelden er drie regels:

- Combineer een resultaat nooit met nieuwere invoer. [Een verouderd resultaat](./model-header#the-result-that-is-too-old) laat deze valkuil zien in de data van Svedala.
- Reken na elke wijziging van de invoer opnieuw.
- Corrigeer een waarde in SV niet met de hand. Verander de invoer.

Een server voor modellen kan dit voor je bewaken. [Werken met cimnemom](./work-with-cimnemom#calculate-a-power-flow) laat een server zien die oude resultaten weglaat en nieuwe berekent.

*Bronnen: beschrijvingen in de vocabulaires van CGMES 3.0 uit de [ENTSO-E Application Profiles Library](https://github.com/entsoe/CGMES-AP) (IEC 61970-600-2). IEC 61970-456 beschrijft doorgerekende toestanden. De spanningsbereiken en het N-1-criterium staan in [Verordening (EU) 2017/1485](https://eur-lex.europa.eu/eli/reg/2017/1485/oj), bijlage II en artikel 35.*

Volgende: [De grens tussen twee netten](./boundaries)
