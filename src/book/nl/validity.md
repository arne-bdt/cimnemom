---
original: "997bf999db7d"
---

# Wat betekent "geldig"?

"Het bestand is geldig." Een geruststellende zin, tot je vraagt: geldig volgens wat?

Denk aan een brief. De spelling klopt, de grammatica klopt, het verhaal is logisch, en toch kan het van a tot z gelogen zijn. Met netmodellen is het net zo. We nemen het daarom stap voor stap door.

Voor deze pagina zit Svedala te goed in elkaar. Daarom hebben we Hammarvattnet genomen en daar het een en ander stukgemaakt. **De fouten in de voorbeelden met Hammarvattnet zijn van ons** en horen niet bij de data van ENTSO-E.

## Stap 1: zijn alle waarden er? {#step-1-are-the-values-there}

Is elke verplichte waarde aanwezig? Is het een getal waar een getal hoort? ENTSO-E publiceert zulke regels voor elk profiel.

<cim-example src="required-values.ttl"></cim-example>

Eén vermogensschakelaar heeft geen normale stand. Bij een andere staat "closed" (gesloten), terwijl het profiel alleen "true" (waar) of "false" (onwaar) toelaat. Een mens begrijpt dat wel. Een programma niet, en daar is een norm nu juist voor.

## Stap 2: past alles in elkaar? {#step-2-do-the-pieces-fit}

Nu kijken we naar de verbindingen. Heeft een vermogensschakelaar twee kanten? Leidt elke terminal naar een knooppunt dat bestaat?

<cim-example src="connections.ttl"></cim-example>

Trek niet te snel een conclusie uit de tweede bevinding. Het knooppunt staat niet in *deze* data. Staat het wel in de boundary, dan is alles in orde, en hebben we alleen te weinig data meegenomen. Bepaal bij elke verwijzing naar een ander profiel eerst welke grafen in de controle horen.

## Ook de grens heeft een controle nodig {#the-border-needs-a-check-too}

Een [boundary](./boundaries) is een model als alle andere. Deze controle gebruikt de echte, ongewijzigde data. Heeft elk punt een knooppunt en een grens? Zijn de twee kanten van een grens verschillend?

<cim-example src="boundary-rules.ttl"></cim-example>

Alle punten zijn compleet. Maar één grens heeft aan beide kanten de landcode `EH`, hoewel de namen Espheim en Svedala erbij staan. Dat is een klein foutje in de gepubliceerde testdata. Geen enkele berekening heeft die code nodig, dus klaagt er ook geen.

In de lijst met grafen onder het voorbeeld staan alleen de boundaries. Om de bedrijfsmiddelen op ontbrekende knooppunten te controleren, zoals in stap 2, zet je daar de bedrijfsmiddelen *en* de boundaries in.

## Stap 3: kan dit waar zijn? {#step-3-can-this-be-true}

Het model is compleet, en alles is met elkaar verbonden. Maar is het ook geloofwaardig?

<cim-example src="plausible-values.ttl"></cim-example>

De regel komt uit het vocabulaire van CGMES: zijde 1 van een transformator heeft de hoogste spanning. Bij onze transformator hebben we de twee spanningen verwisseld, en dus valt hij door de mand.

Deze regel ziet er anders uit dan de andere. Met de eenvoudige woorden van SHACL bekijk je één waarde tegelijk, maar hier vergelijken we de waarden van twee objecten. Daarom bevat de regel een SPARQL-query. Die lees je zo:

- `sh:sparql` zegt: de regel is een query. De tekst van de query staat na `sh:select`.
- `$this` is het object dat de regel op dat moment controleert. `sh:targetClass` levert de objecten een voor een aan.
- **Elke rij van het resultaat is een fout.** De query beschrijft dus het foute geval en niet het goede. Geen rijen betekent dat alles in orde is.
- De query staat op zichzelf en heeft dus ook eigen regels met `PREFIX` nodig. Gepubliceerde SHACL-regels gebruiken daar vaak `sh:prefixes` voor. Vaak geven ze ook `?value` terug, en dan staat die waarde in het rapport.

Nu een eigen regel, voor het echte Svedala. De reactantie van een bovengrondse lijn (in België: luchtlijn) is meestal ruim onder 1 ohm per kilometer. Kloppen de [tien meter van lijn CL13](./dictionary#values-and-their-units) wel?

<cim-example src="line-length.ttl"></cim-example>

Nee, en CL13 is niet de enige: 90 van de 97 lijnen zakken. Alle lijnen binnen Svedala hebben een lengte van 0,01 km. Alleen bij de zeven lijnen naar de buren staat een echte lengte. Die 0,01 moet wel een dummywaarde zijn. De loadflow heeft de lengte niet nodig, dus het viel niemand op, of niemand zat ermee. Maar een programma dat uit deze waarde de kosten van een lijn berekent, heeft een probleem.

Onze regel geeft maar een waarschuwing. SHACL kent drie niveaus: `sh:Violation` (overtreding), `sh:Warning` (waarschuwing) en `sh:Info` (informatie). De eerste kolom van de tabel toont het niveau. Maak gebruik van dat onderscheid: als alles een fout is, leest niemand het rapport nog.

## Stap 4: kun je ermee rekenen? {#step-4-does-it-calculate}

Een model kan aan elke shape voldoen, en toch vindt de loadflow geen oplossing. Of hij vindt er een met 40 kV in een 135 kV-net. Geen enkele shape vervangt de berekening.

ENTSO-E heeft al deze vragen in acht niveaus verdeeld, voor het proces rond het gemeenschappelijke netwerkmodel. De regels in de bijbehorende handleiding zijn voor CGMES 2.4, maar de volgorde is bij elke versie zinvol:

| Niveau | Vraag |
|---|---|
| 1 | Klopt de bestandsnaam? |
| 2 | Kloppen de syntaxis en de header? |
| 3 | Is elk bestand op zichzelf correct? |
| 4 | Kunnen we de bestanden samenvoegen? |
| 5 | Zijn de profielen het met elkaar eens? |
| 6 | Zijn de waarden plausibel? |
| 7 | Zijn de buren het met elkaar eens? |
| 8 | Convergeert de loadflow, en is het resultaat plausibel? |

De volgorde bespaart tijd. Niemand heeft een loadflow nodig voor een bestand zonder header.

## De regel die niets ziet {#the-rule-that-sees-nothing}

Deze shape vraagt elke `cim:Switch` naar zijn normale stand. We weten dat één vermogensschakelaar er geen heeft. Voer de shape uit:

<cim-example src="switch-shape.ttl"></cim-example>

Geen bevindingen, terwijl er wel een fout in zit. Je kent deze valkuil al van de [klassen](./classes): nergens in de data staat dat een vermogensschakelaar een schakelaar is. Volgens de SHACL-standaard geldt een shape ook voor alle subklassen, maar alleen als de klassenboom in de data staat die je valideert.

::: tip Probeer het zelf
Voeg ` cgmes:schema:EQ` toe aan de lijst van grafen. Nu kent de regel de klassenboom, en vindt hij de vermogensschakelaar wel.
:::

Niet alle tools doen dit op dezelfde manier. ENTSO-E omzeilt het probleem in de shapes voor CGMES 3.0 door elke klasse apart te noemen: `sh:targetClass cim:Breaker, cim:Disconnector, …`. Zo'n lijst is langer, maar werkt overal. Iemand moet hem dan wel compleet houden.

## Wie vertelt je welke grafen je nodig hebt? {#who-tells-you-which-graphs}

Al drie keer had een controle meer data nodig dan je eerst dacht: de toestand van de vermogensschakelaars, de boundary en de klassenboom. En elke keer moest iemand dat maar net weten. Een programma kan het niet raden, en een ontbrekende graaf geeft vaak geen foutmelding. Eigenlijk hoort er dus een etiket op het profiel zelf: "Om mij te begrijpen, heb je ook deze profielen nodig."

Voor zulke etiketten bestaat een vocabulaire. Het W3C heeft het in 2019 gepubliceerd, onder de korte naam DX-PROF. ENTSO-E levert al bij elk profiel van CGMES 3.0 een klein bestand in deze vorm. Dat is RDF, dus je kunt er vragen aan stellen:

<cim-example src="profile-needs.rq"></cim-example>

SSH bouwt voort op EQ. Loadflowresultaten bouwen voort op drie profielen. De bedrijfsmiddelen staan op zichzelf.

In hetzelfde bestand staat ook wat er allemaal bij een profiel hoort, en welke rol elk onderdeel heeft. `vocabulary` is het woordenboek, met de klassenboom die we net misten. `constraints` en `validation` zijn bestanden met SHACL-regels.

<cim-example src="profile-files.rq"></cim-example>

Daarmee redt een programma het in zijn eentje. Je zegt "controleer deze SSH", en het programma zoekt de regels erbij, ziet dat het ook EQ nodig heeft, en laadt de twee woordenboeken.

::: warning Nog niet alles is er
- **De boundary ontbreekt.** De beschrijving van EQ noemt geen ander profiel. Niemand waarschuwt je dus voor het verdwenen knooppunt uit stap 2.
- **Ook de netcodeprofielen hebben beschrijvingen**, bijvoorbeeld voor uitvalsituaties en remediërende maatregelen. Maar in geen daarvan staat welke andere profielen nodig zijn (stand van december 2026). Een uitvalsituatie zonder het bijbehorende net is maar het halve verhaal.
- **Een etiket gaat over profielen, niet over bestanden.** Er staat "EQ" op, maar niet van wie die EQ is, of voor welk uur. Daarvoor heb je nog steeds de [modelheader](./model-header) nodig.
:::

Deze kant gaat het op. Volgens de metadataspecificatie van ENTSO-E hoort de header van een dataset te verwijzen naar de beschrijving van het profiel. De ontvanger weet dan welke regels er gelden, zonder lijstje in een e-mail. Zolang niet elke beschrijving compleet is, is dit een goed begin en niet meer dan dat. Blijf dus vragen: is alle data er?

## Wat geen regel kan vinden {#what-no-rule-can-find}

Stel dat een vermogensschakelaar volgens de toestand gesloten is, terwijl de echte schakelaar buiten open staat. Dan is het model op alle acht niveaus geldig. Het klopt alleen niet. Geldig betekent "voldoet aan deze regels". Het betekent nooit "waar".

En als een controle geen problemen meldt, stel dan nog één vraag: heeft ze wel iets gecontroleerd?

*Bronnen: ENTSO-E Quality of CGMES Datasets and Calculations, versie 4.1.4, voor de niveaus; ENTSO-E Application Profiles, versie 3.0.2, voor de voorwaarden (constraints) en de beschrijvingen van de profielen; ENTSO-E Network Code Application Profile Library; ENTSO-E Metadata for Dataset and Distribution Specification, versie 2.4.0; W3C, [The Profiles Vocabulary](https://www.w3.org/TR/dx-prof/), een Working Group Note uit 2019.*

Volgende: [Het SPARQL-kookboek](./cookbook)
