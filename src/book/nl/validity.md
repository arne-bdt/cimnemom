---
original: "27b4687be303"
---

# Wat betekent "geldig"?

"Het bestand is geldig." Een geruststellende zin, tot je vraagt: geldig volgens wat?

Denk aan een brief. De spelling kan kloppen, de grammatica kan kloppen, de boodschap kan logisch zijn, en toch kan het een leugen zijn. Met netmodellen is het net zo. We beklimmen de ladder tree voor tree.

Svedala is te goed gemaakt voor deze pagina. Dus namen we Hammarvattnet en maakten we het stuk. **De fouten in de voorbeelden met Hammarvattnet zijn van ons**, en horen niet bij de data van ENTSO-E.

## Stap 1: zijn de waarden er? {#step-1-are-the-values-there}

Is elke verplichte waarde aanwezig? Is het een getal waar een getal hoort? ENTSO-E publiceert zulke regels voor elk profiel.

<cim-example src="required-values.ttl"></cim-example>

Eén vermogensschakelaar heeft geen normale stand. Een andere zegt "closed" (gesloten) waar het profiel waar of onwaar wil. Een mens begrijpt dat. Een programma niet, en daar is een norm nu juist voor.

## Stap 2: passen de stukken? {#step-2-do-the-pieces-fit}

Nu kijken we naar verbindingen. Heeft een vermogensschakelaar twee kanten? Leidt elke terminal naar een knooppunt dat bestaat?

<cim-example src="connections.ttl"></cim-example>

De tweede bevinding vraagt om voorzichtigheid. Het knooppunt staat niet in *deze* data. Staat het in de boundary, dan is alles in orde, en hebben we alleen te weinig gevalideerd. Bepaal bij elke verwijzing naar een ander profiel eerst welke grafen in de controle horen.

## Ook de grens heeft een controle nodig {#the-border-needs-a-check-too}

Een [boundary](./boundaries) is een model als elk ander model. Deze controle gebruikt de echte, ongewijzigde data. Heeft elk punt een knooppunt en een grens? Zijn de twee kanten van een grens verschillend?

<cim-example src="boundary-rules.ttl"></cim-example>

Alle punten zijn compleet. Maar één grens heeft aan beide kanten de landcode `EH`, hoewel haar naam Espheim en Svedala noemt. Dat is een klein foutje in de gepubliceerde testdata. Geen berekening heeft de code nodig, dus geen berekening klaagt.

In de lijst met grafen onder het voorbeeld staan alleen de boundaries. Wil je de bedrijfsmiddelen op ontbrekende knooppunten controleren, zoals in stap 2, zet daar dan de bedrijfsmiddelen *en* de boundaries in.

## Stap 3: kan dit waar zijn? {#step-3-can-this-be-true}

Het model is compleet en verbonden. Is het ook redelijk?

<cim-example src="plausible-values.ttl"></cim-example>

Dit komt uit het vocabulaire van CGMES: zijde 1 van een transformator heeft de hoogste spanning. We hebben de twee spanningen van onze transformator verwisseld, dus de regel vindt hem.

Deze regel ziet er anders uit dan de andere. De eenvoudige woorden van SHACL kijken naar één waarde tegelijk, en hier vergelijken we de waarden van twee objecten. Daarom bevat de regel een SPARQL-query. Lees haar zo:

- `sh:sparql` zegt: de regel is een query. De tekst van de query staat na `sh:select`.
- `$this` is het object dat de regel op dat moment controleert. `sh:targetClass` levert ze allemaal aan, het ene na het andere.
- **Elke rij van het resultaat is een fout.** De query beschrijft dus het foute geval, en niet het goede. Geen rij betekent dat alles in orde is.
- De query is een zelfstandige tekst, dus ze heeft haar eigen regels met `PREFIX`. Gepubliceerde regels gebruiken daar vaak `sh:prefixes` voor. Veel ervan geven ook `?value` terug, en het rapport toont dan die waarde.

Nu een eigen regel, voor het echte Svedala. De reactantie van een bovengrondse lijn (in België: luchtlijn) is meestal ruim onder 1 ohm per kilometer. Kloppen de [tien meter van lijn CL13](./dictionary#values-and-their-units) wel?

<cim-example src="line-length.ttl"></cim-example>

Nee, en CL13 is niet de enige: 90 van de 97 lijnen zakken. Alle lijnen binnen Svedala hebben een lengte van 0,01 km. Alleen de zeven lijnen naar de buren hebben een echte. De 0,01 moet wel een dummywaarde zijn. De loadflow heeft de lengte niet nodig, dus niemand merkte het of maakte zich er druk om. Maar een programma dat uit deze waarde de kosten van een lijn berekent, heeft een probleem.

De regel is maar een waarschuwing. SHACL kent drie niveaus: `sh:Violation` (overtreding), `sh:Warning` (waarschuwing) en `sh:Info` (informatie). De eerste kolom van de tabel toont het niveau. Gebruik de niveaus. Als alles een fout is, houden mensen op met lezen.

## Stap 4: kun je ermee rekenen? {#step-4-does-it-calculate}

Een model kan aan elke shape voldoen, en toch vindt de loadflow geen oplossing. Of hij vindt er een met 40 kV in een 135 kV-net. Geen enkele shape vervangt de berekening.

ENTSO-E verdeelt al deze vragen voor zijn proces voor het gemeenschappelijke netwerkmodel in acht niveaus. De regels in dat document zijn voor CGMES 2.4, maar de volgorde is voor elke versie zinvol:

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

Geen bevindingen, en dat is fout. Je kent deze valkuil van de [klassen](./classes): niets in de data zegt dat een vermogensschakelaar een schakelaar is. Volgens de SHACL-standaard geldt een shape ook voor alle subklassen, maar alleen als de klassenboom in de data staat die je valideert.

::: tip Probeer het zelf
Voeg ` cgmes:schema:EQ` toe aan de lijst van grafen. Nu kent de regel de boom, en vindt ze de vermogensschakelaar.
:::

Niet alle tools doen dit op dezelfde manier. De shapes die ENTSO-E voor CGMES 3.0 publiceert, omzeilen de vraag en noemen elke klasse: `sh:targetClass cim:Breaker, cim:Disconnector, …`. Die lijst is langer, en werkt overal. Maar iemand moet hem compleet houden.

## Wie vertelt je welke grafen? {#who-tells-you-which-graphs}

Nu al drie keer had een controle meer data nodig dan je eerst dacht: de toestand van de vermogensschakelaars, de boundary, en de klassenboom. Elke keer moest iemand dat weten. Een programma kan het niet raden, en een ontbrekende graaf geeft vaak geen fout. Dus heeft het profiel zelf een etiket nodig dat zegt: "om mij te begrijpen, heb je ook deze nodig".

Er is een vocabulaire voor zulke etiketten. Het W3C publiceerde het in 2019, en de korte naam is DX-PROF. ENTSO-E levert al één klein bestand in deze vorm voor elk profiel van CGMES 3.0. Het is RDF, dus je kunt het vragen stellen:

<cim-example src="profile-needs.rq"></cim-example>

SSH bouwt voort op EQ. Loadflowresultaten bouwen voort op drie profielen. De bedrijfsmiddelen staan op zichzelf.

Hetzelfde bestand geeft ook een lijst van wat er bij een profiel hoort, en geeft elk deel een rol. `vocabulary` is het woordenboek, met de klassenboom die we net misten. `constraints` en `validation` zijn bestanden met SHACL-regels.

<cim-example src="profile-files.rq"></cim-example>

Hiermee kan een programma het werk alleen doen. Je zegt "controleer deze SSH". Het vindt de regels, ziet dat het ook EQ nodig heeft, en laadt de twee woordenboeken.

::: warning Nog niet alles is er
- **De boundary ontbreekt.** De beschrijving van EQ noemt geen ander profiel. Dus waarschuwt niemand je voor het verdwenen knooppunt uit stap 2.
- **Ook de Network Code-profielen hebben beschrijvingen**, bijvoorbeeld voor uitvalsituaties en remediërende maatregelen. Maar in december 2026 zegt geen daarvan welke andere profielen het nodig heeft. Een uitvalsituatie zonder het bijbehorende net is maar het halve verhaal.
- **Een etiket gaat over profielen, niet over bestanden.** Het zegt "EQ". Het zegt niet van wie die EQ is, of voor welk uur. Daarvoor heb je nog steeds de [modelheader](./model-header) nodig.
:::

Dit is de richting voor de toekomst. De metadataspecificatie van ENTSO-E verwacht dat de header van een dataset de beschrijving van zijn profiel noemt. De ontvanger kent dan alle regels die gelden, zonder een lijst in een e-mail. Behandel het als een goed begin zolang niet elke beschrijving compleet is, en blijf vragen: is alle data er?

## Wat geen regel kan vinden {#what-no-rule-can-find}

Zegt de toestand dat een vermogensschakelaar gesloten is, en staat de echte schakelaar buiten open, dan is het model op alle acht niveaus geldig. Het klopt alleen niet. Geldig betekent "volgt deze regels". Het betekent nooit "waar".

En als een controle geen problemen meldt, stel dan nog één vraag: heeft ze wel iets gecontroleerd?

*Bronnen: ENTSO-E Quality of CGMES Datasets and Calculations, versie 4.1.4, voor de niveaus; ENTSO-E Application Profiles, versie 3.0.2, voor de voorwaarden (constraints) en de beschrijvingen van de profielen; ENTSO-E Network Code Application Profile Library; ENTSO-E Metadata for Dataset and Distribution Specification, versie 2.4.0; W3C, [The Profiles Vocabulary](https://www.w3.org/TR/dx-prof/), een Working Group Note uit 2019.*

Volgende: [Het SPARQL-kookboek](./cookbook)
