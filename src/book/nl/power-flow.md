---
original: "aec19bed7d91"
---

# Een loadflowresultaat lezen

Je weet wat er gebouwd is, en je weet welke schakelaars gesloten zijn. Waar gaat het vermogen heen? Niemand vertelt de lijnen hoeveel ze moeten transporteren. Dat beslist de natuurkunde, en een **loadflowberekening** (power flow) rekent het antwoord uit.

## Wat erin gaat, en wat eruit komt {#what-goes-in-what-comes-out}

Een loadflow berekent één moment waarop het net in een stationaire toestand is. Daar zijn drie dingen voor nodig:

| Invoer | Geeft antwoord op | Voorbeeld |
|---|---|---|
| EQ | Wat is er? | De weerstand van een lijn |
| SSH | Wat nemen we aan? | De belasting van een stad, de productie van een generator, de stand van een schakelaar |
| TP | Wat is één topologisch knooppunt? | Een [topologieprocessor](./topology#from-nodes-to-buses) leidt het af uit de schakelaars. Veel tools doen dat als hun eerste stap. |

De onbekende waarden zijn de spanningen: één grootte en één hoek voor elk knooppunt. Zodra je die kent, kun je elke vermogensstroom met een formule berekenen. Het resultaat is het SV-profiel. Dit zijn de objecten daarvan in Svedala:

| Klasse | Objecten | Betekenis |
|---|---|---|
| `cim:SvVoltage` | 118 | Grootte (kV) en hoek (graden) van de spanning op een topologisch knooppunt |
| `cim:SvPowerFlow` | 2.409 | Werkzaam vermogen (MW, in België: actief vermogen) en blindvermogen (Mvar, in België ook: reactief vermogen) op een terminal |
| `cim:SvTapStep` | 11 | De stand van een trappenschakelaar van een transformator |
| `cim:SvShuntCompensatorSections` | 46 | Hoeveel secties van een compensatiemiddel zijn ingeschakeld |
| `cim:SvSwitch` | 1.470 | De [stand van een schakelaar](./switch-state) in de berekening |
| `cim:SvStatus` | 1.916 | Is dit bedrijfsmiddel in de berekening in bedrijf? |
| `cim:TopologicalIsland` | 2 | Knooppunten die met elkaar verbonden zijn |

Geen daarvan heeft een naam waar je iets aan hebt. Een SV-object is een plakbriefje op iets uit EQ of TP. Zonder die profielen is het alleen een getal.

## Begin met de spanningen {#start-with-the-voltages}

Dit zijn de tien hoogste spanningen van het 400 kV-net. De laatste kolom vergelijkt ze met de nominale spanning:

<cim-example src="power-flow-voltages.rq"></cim-example>

454 kV! In het grootste deel van Europa eindigt het gebruikelijke bereik voor een 400 kV-net bij 105%, en dat is 420 kV. Wiskundig is de berekening dus in orde, en het net niet. Dit is testdata, dus er is geen apparatuur beschadigd.

::: tip Probeer het zelf
Verander `DESC(?percent)` in `?percent`, en haal de regel met `FILTER` weg. Nu zie je de laagste spanningen van alle knooppunten. De laagste is 96,2%.
:::

De hoek is minder vertrouwd, maar vertelt meer over de vermogensstroom. Werkzaam vermogen gaat meestal van het knooppunt met de grotere hoek naar het knooppunt met de kleinere. Denk aan water dat van een helling loopt. Alleen het *verschil* heeft betekenis. Iemand moet dus zeggen waar nul is.

## Eilanden, en het knooppunt waar nul is {#islands-and-the-bus-where-zero-is}

Een topologisch eiland is een groep knooppunten die met elkaar verbonden zijn. Elk eiland heeft één knooppunt als hoekreferentie, `cim:TopologicalIsland.AngleRefTopologicalNode`. Deze query begint met alle topologische knooppunten van TP en zoekt hun eilanden:

<cim-example src="power-flow-islands.rq"></cim-example>

Lees het van onderaf:

- `Island_002` heeft twee knooppunten. Het is de grensverbinding `TieLine_SD_BO3`, met een spanning van de andere kant van de grens. Haar uiteinde in Svedala is niet met de rest van het net verbonden.
- `Island_001` is het hoofdnet, met 116 knooppunten.
- De eerste rij heeft geen eiland. Deze 119 knooppunten hebben geen spanning, en een daarvan is de eenzame [rail C130](./topology#from-nodes-to-buses) in Storfors.

Een ontbrekende spanning betekent niet 0 kV. Ze betekent dat de berekening niets over dit knooppunt zegt. Vul het gat niet op met een nul.

## Iemand moet het verschil betalen {#somebody-must-pay-the-difference}

Voor de berekening kent niemand de verliezen. Niemand kan dus vooraf zeggen hoeveel alle generatoren samen moeten leveren. De gebruikelijke truc: één plaats houdt haar aangenomen waarde niet vast en neemt het verschil op zich. Die plaats heet de **swingbus**, of de **slack**. Sommige tools verdelen het verschil over meerdere generatoren.

We vinden hem als we de aanname in SSH vergelijken met het resultaat in SV:

<cim-example src="power-flow-slack.rq"></cim-example>

Er wijkt maar één machine af. Van `HÄLLAN_G1` was aangenomen dat ze 493 MW levert, en ze levert 94 MW. (Waarom is dat negatief? Zie de volgende paragraaf.) Haar knooppunt is ook de hoekreferentie, met precies 0 graden. De twee taken gaan vaak samen, maar ze zijn niet hetzelfde: de ene gaat over megawatts, en de andere over hoeken.

Kijk nu naar de omvang. De slack verschoof met 399 MW, en alle andere machines hielden hun waarde. De aannames pasten niet bij elkaar: er zat 399 MW te veel productie in, ook als je de verliezen al meerekent. Een grote slack is een goede reden om nog eens naar de invoer te kijken.

## Welke kant stroomt het op? {#which-way-does-it-flow}

`cim:SvPowerFlow.p` hoort bij een terminal, en [het teken is een richting](./numbers#the-sign-is-a-direction). Positief betekent: van het knooppunt het bedrijfsmiddel in. Een belasting is dus positief, en een generator is negatief. Een lijn heeft twee terminals, dus ze heeft twee waarden:

<cim-example src="power-flow-line-ends.rq"></cim-example>

Aan uiteinde 1 neemt lijn CL1 491,567 MW af van haar knooppunt. Aan uiteinde 2 heeft ze −480,449 MW, dus daar geeft ze vermogen terug. Het vermogen stroomt van uiteinde 1 naar uiteinde 2, van 14,3 naar 2,6 graden. Bergafwaarts.

In FL11 stroomt het vermogen van uiteinde 2 naar uiteinde 1. De nummers van de uiteinden zeggen niets over de richting. Dat doet alleen het teken.

**Tel de twee waarden op**, en je hebt de verliezen:

- CL1: 491,567 − 480,449 = 11,118 MW
- FL11: 410,045 − 391,892 = 18,153 MW

Dat verwarmt de lucht. Voor het werkzame vermogen mag de som niet negatief zijn, want een lijn produceert geen energie. Doe hetzelfde met de laatste kolom, en je krijgt −50 Mvar voor CL1. Dat is geen fout. Een lange lijn is ook een condensator. Zolang ze minder transporteert dan haar natuurlijk vermogen, levert ze blindvermogen. Bij 400 kV kan dat tot enkele honderden megawatts het geval zijn.

Het [kookboek](./cookbook#which-lines-lose-the-most) vindt de lijnen met de grootste verliezen. Voor het hele net zag je de som in [Maak kennis met Svedala](./meet-svedala#who-makes-the-power-and-who-takes-it): 208 MW.

## Hoe vol is een lijn? {#how-full-is-a-line}

Voor de belastingsgraad heb je een stroom en een grenswaarde nodig. SV heeft geen stroom, dus bereken je die uit vermogen en spanning, zoals in [Getallen die liegen](./numbers#is-the-line-overloaded). Deel die stroom daarna door de permanente grenswaarde. Een lijn heeft aan elk uiteinde een andere stroom, en de grootste telt.

<cim-example src="power-flow-loading.rq"></cim-example>

SPARQL kent geen wortel, dus de laatste kolom is het *kwadraat* van de belastingsgraad. Een waarde boven 1 is een overbelasting. De wortel van 1,183 is 1,09: CL5 zit op 109% van haar grenswaarde. De volgende lijn heeft 0,514, en dat is 72%.

::: tip Probeer het zelf
Verander `MAX(?square)` in `MIN(?square)` in de regel met `SELECT` en in de regel met `ORDER BY`. Nu telt het uiteinde met de kleinste stroom. Hoe ziet CL5 er van daaruit uit?
:::

## Is de berekening geconvergeerd? {#did-it-converge}

Voor de spanningen bestaat geen directe formule. Een tool begint met een schatting, kijkt naar de restfout op elk knooppunt, verbetert de schatting, en herhaalt dat. Is de restfout op elk knooppunt kleiner dan een kleine tolerantie, dan is de berekening **geconvergeerd**. Ze heeft een oplossing.

Soms wordt de restfout niet kleiner. Dan *divergeert* de berekening, en is er geen resultaat dat je kunt gebruiken. Typische oorzaken:

- Het net kan het aangenomen vermogen niet transporteren. Dat is een echte bevinding over het net.
- Een invoerwaarde is fout: een belasting in kW in plaats van MW, of een weerstand waarin de komma is weggevallen.
- Een eiland heeft geen generator die de spanning regelt.
- De eerste schatting lag te ver weg. Een andere start kan helpen.

Wat zie je daarvan in de data? Misschien helemaal geen SV-model, of spanningen voor maar een deel van de eilanden. `cim:SvStatus.inService` beantwoordt de vraag niet. De beschrijving daarvan zegt dat het bedrijfsmiddel in bedrijf kan zijn, ook al heeft niemand zijn eiland doorgerekend. Tel dus de spanningen, zoals in het voorbeeld met de eilanden.

En andersom: geconvergeerd betekent niet goed. Het resultaat van Svedala heeft 454 kV en een overbelaste lijn. De berekening accepteert beide.

## Wat als een lijn uitvalt? {#what-if-a-line-fails}

Ook een net zonder overbelasting kan in gevaar zijn. Stel je twee transformatoren naast elkaar voor, elk op 70% van zijn grenswaarde. Een van de twee valt uit. Zijn vermogen verdwijnt niet, het neemt de andere weg, en de tweede transformator zit nu op ongeveer 140%. Schakelt de beveiliging ook die uit, dan krijgt het volgende netelement nog meer te verwerken. Zo beginnen grote black-outs.

Een netbeheerder stelt daarom na elke loadflow een tweede vraag: *overleeft het net de uitval van elk afzonderlijk netelement?* Dat is het **N-1-criterium**: van de N elementen ontbreekt er één. Europese regels maken er een dagelijkse plicht van voor de transmissiesysteembeheerders.

In de data zit hier geen truc voor. Een tool haalt één element weg, berekent de loadflow opnieuw, vergelijkt het resultaat met de grenswaarden, en zet het element terug. Dan doet hij hetzelfde met het volgende. Een net met 9.000 elementen heeft 9.000 loadflows nodig.

Drie soorten antwoorden zijn slecht nieuws:

- **Een overbelasting of een verkeerde spanning** ergens anders in het net.
- **Een deel van het net zonder voeding**, omdat het element de enige verbinding was.
- **Helemaal geen oplossing.** De berekening divergeert, en misschien doet het echte net dat ook. Bekijk zo'n geval het eerst.

Een grenswaarde voor korte tijd helpt hier. Kan de tweede transformator tien minuten lang 140% aan, dan heeft de bedrijfsvoering tien minuten om in te grijpen. Daarom heeft een grenswaarde in EQ een type met een [duur](./numbers#is-the-line-overloaded).

[Werken met cimnemom](./work-with-cimnemom#calculate-a-power-flow) laat een server zien die deze berekeningen doet.

## Een resultaat heeft een houdbaarheidsdatum {#a-result-has-an-expiry-date}

Een SV-model beantwoordt één vraag: wat gebeurt er met *precies deze* EQ, SSH en TP? Zijn [header](./model-header#follow-the-chain) noemt het TP-model dat het nodig heeft, en dat leidt naar de SSH en de EQ.

Nu verandert iemand één belasting in SSH. Het SV-bestand is nog steeds geldig en heeft nog steeds een datum. Maar het beschrijft een net dat niemand meer aanneemt. Elke spanning kan anders zijn, ook ver weg van de wijziging. Is er een schakelaar omgezet, dan kunnen ook de topologische knooppunten veranderen, en plakken sommige briefjes van SV nergens meer op.

Dus zijn er drie regels:

- Combineer een resultaat nooit met nieuwere invoer. [Het resultaat dat te oud is](./model-header#the-result-that-is-too-old) laat deze valkuil zien in de data van Svedala.
- Reken na elke wijziging van de invoer opnieuw.
- Corrigeer een waarde in SV niet met de hand. Verander de invoer.

Een server voor modellen kan dit voor je bewaken. [Werken met cimnemom](./work-with-cimnemom#calculate-a-power-flow) laat er een zien die oude resultaten weglaat en nieuwe berekent.

*Bronnen: beschrijvingen in de vocabulaires van CGMES 3.0 uit de [ENTSO-E Application Profiles Library](https://github.com/entsoe/CGMES-AP) (IEC 61970-600-2). IEC 61970-456 beschrijft doorgerekende toestanden. De spanningsbereiken en het N-1-criterium staan in [Verordening (EU) 2017/1485](https://eur-lex.europa.eu/eli/reg/2017/1485/oj), bijlage II en artikel 35.*

Volgende: [De grens tussen twee netten](./boundaries)
