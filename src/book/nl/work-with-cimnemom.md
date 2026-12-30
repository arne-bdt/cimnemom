---
original: "02bcc82852e1"
---

# Werken met cimnemom

Dit boek gaat over versies, merges, contexten en resultaten die te oud zijn. [cimnemom](https://github.com/arne-bdt/cimnemom) is de server die erbij hoort, en die doet deze dingen elke dag. Deze pagina is een rondleiding door de webinterface. Je hebt haar niet nodig om het boek te lezen.

Het is een jong project, en nog niet klaar voor productief gebruik. Doe de rondleiding dus met voorbeelddata. De webinterface is in het Engels. Daarom staan de namen van knoppen en menu's hier ook in het Engels.

## De demo starten {#start-the-demo}

Je hebt Docker met Compose nodig, en een kopie van de [repository](https://github.com/arne-bdt/cimnemom). Dit commando bouwt en start alles. De eerste keer vraagt geduld.

```sh
docker compose -f compose.demo.yaml up --build --wait
```

Open `http://localhost:8080`. De demo bevat de dataset `demo` met Svedala en Belgovia, een paar regels en drie projecten. Er zijn ook vier gebruikers. De [README](https://github.com/arne-bdt/cimnemom#try-the-demo) geeft een lijst met hun wachtwoord.

| Gebruiker | Rol | Tijdens deze rondleiding |
|---|---|---|
| `uma` | Model user (modelgebruiker) | Leest |
| `mona` | Modeler (modelleur) | Verandert data in branches, en vraagt om een beoordeling |
| `max` | Model manager (modelmanager) | Keurt wijzigingen voor de branch `main` goed |
| `ada` | Model administrator (modelbeheerder) | Beheert schema's, regels, datasets en rechten |

Begin als `mona`. Wil je tegelijk `max` zijn, open dan een privévenster.

::: warning De demo en de voorbeelden van dit boek
De demo heeft een login, en dit boek stuurt nooit een wachtwoord of een token. **Mijn endpoint gebruiken** werkt dus niet met de demo. Wil je [je eigen net vragen stellen](./own-data), start cimnemom dan zonder login op je computer.
:::

## De weg vinden {#find-your-way}

Het menu groepeert de pagina's naar soort werk. Boven elke pagina kies je de **Dataset** en de **Version** (versie). "Current data (main)" is de versie die alle gebruikers delen. De andere versies hebben de namen van projecten en wijzigingen, met de naam van de branch tussen haakjes. Dezelfde balk noemt de tijdzone van alle tijden. De knop "Help" legt de pagina uit en verwijst naar een hoofdstuk van dit boek.

Ben je de weg kwijt, ga dan naar "Start". Die pagina toont hoeveel stations, lijnen en belastingen het net heeft, je openstaande werk, de beoordelingen die op je wachten, de problemen in de data, en de laatste wijzigingen.

## Je data inladen {#bring-in-your-data}

*Het probleem: een CIMXML-bestand zegt niet welke waarden getallen zijn, en modellen zijn van elkaar afhankelijk.*

In de demo is deze stap al gedaan. Voor je eigen net gebruik je een installatie zonder login, waar je alle rechten hebt. Ga naar "Datasets and branches" voor de eerste twee stappen, en naar "Import and export" voor de andere:

1. **Een dataset.** Vul een naam in en kies "Make a dataset". Dat is een container met een eigen geschiedenis.
2. **Schema's.** Kies "Add schemas" en neem de RDFS-bestanden van je profielen van [ENTSO-E](https://github.com/entsoe/CGMES-AP). Dat is het [woordenboek](./dictionary): daaruit kent de server types en eenheden.
3. **Gemeenschappelijke data en boundaries.** Dat zijn de objecten die [alle netten delen](./boundaries).
4. **Netten.** EQ, SSH, en daarna TP en SV als je ze hebt. Een ZIP-archief met allemaal erin is prima.

Gebruik voor stap 3 en 4 "Import models". Kijk eerst naar het veld "Content" (inhoud). De gebruikelijke waarde is "as the header tells": zoals de header zegt. Een CGMES 3.0-boundary met de oudere header `md:FullModel` kan op een net lijken. Kies voor zo'n bestand "boundary". Kies voor gemeenschappelijke data met deze header "common data".

Elk bestand of archief wordt één **commit**: een versie met een auteur, een tijd en een bericht. Er wordt niets overschreven. De pagina "History" geeft een lijst van alle commits, en "Models" toont welk model er voor welk tijdstip is.

**Wanneer mag je je bestanden wissen?** De pagina toont de status van elk bestand. Eerst leest de server het bestand. Dan is het *readable* (leesbaar): jij en je collega's kunnen al met de data werken, terwijl de server haar nog naar zijn schijf schrijft. Alleen *saved* (opgeslagen) betekent dat de data ook een stroomuitval overleeft. Bewaar je bestanden dus tot dat moment. Je kunt de pagina ondertussen verlaten, maar wacht tot de server alle bestanden heeft.

Soms mislukt het opslaan, bijvoorbeeld als de server op het verkeerde moment stopt. Dan verdwijnt de data weer, en is het bestand *not saved* (niet opgeslagen). De pagina vertelt je waarom, en je startpagina herinnert je er een week lang aan. Stuur dezelfde bestanden opnieuw, en de herinnering is weg. Bevat je ZIP-archief foute bestanden? Dan wordt er niets geïmporteerd, en een tabel noemt elk fout bestand met zijn probleem.

Wat als twee collega's elk een [verschil](./differences) sturen, en allebei van dezelfde versie zijn uitgegaan? Met de gebruikelijke regel "het laatste bestand wint" verdwijnt het werk van de eerste zonder melding. Hier houdt de server het tweede bestand tegen. Kies "Combine the changes", en je ziet wat het bestand bevat. "Save" voegt de twee samen. Alleen als beiden dezelfde waarde hebben veranderd, moet jij beslissen.

**Een import gaat voor.** Heb je een lijn in `main` gecorrigeerd, en komt daarna de volgende levering zonder jouw correctie? Dan geldt de nieuwe data, en staat jouw correctie alleen nog in de geschiedenis. De server waarschuwt je niet. Maak je eigen wijzigingen dus niet op de plek waar de leveringen binnenkomen. Werk in deze volgorde:

1. Maak je wijzigingen in een eigen branch. Een [project](#plan-the-grid-of-the-future) is de beste keuze.
2. Importeer nieuwe data in de bovenliggende branch (parent), meestal `main`.
3. Kies in het project "Use the newest data of the parent". Dat legt je wijzigingen boven op de nieuwe data. Hebben beide kanten dezelfde waarde veranderd, dan beslis jij.
4. Merge het project in de bovenliggende branch. Nu bevat de nieuwste data jouw wijzigingen.

Waarom een project, en niet alleen een branch? Een model heeft een scenariotijdstip. Zonder project blijft een wijziging bij het tijdstip van de data die je hebt veranderd. Stel dat je de EQ van maandag corrigeert in je branch, en `main` krijgt een EQ voor dinsdag. Na de merge zit je correctie in de EQ van maandag, maar niet in die van dinsdag. Alleen het bijwerken van een project verplaatst haar. Er is een [plan voor stamgegevens zonder tijdstip](https://github.com/arne-bdt/cimnemom/blob/main/docs/studies/master-data-and-scenarios.md), en dan verdwijnt dit verschil.

Nog geen data voor morgen? Aan het einde van de pagina "Models" kun je de invoer van één tijdstip naar een nieuw scenariotijdstip kopiëren. De belastingen van vandaag zijn een goed begin voor morgen.

## Data vinden en begrijpen {#find-and-understand-data}

*Het probleem: één vermogensschakelaar staat in meerdere bestanden, en geen daarvan vertelt het hele verhaal.*

Er zijn drie wegen naar een object:

- **Search** (zoeken) op een naam, een type of een identificatie. Terwijl je typt, zie je de eerste voorstellen: "line" geeft je alle lijnsegmenten. Een ster vervangt willekeurige tekst, bijvoorbeeld `T1*`. De toets `/` start de zoekfunctie op elke pagina.
- **Data** begint met de gebruikelijke bedrijfsmiddelen en hun aantallen, en geeft daarna een lijst van alle types. Een algemeen type bevat zijn speciale types: "Energy consumer" heeft ook de belastingen van het type ConformLoad. Kies een type om de objecten te zien. "Show as a table" geeft je de kolommen die je wilt.
- **Grid structure** (netstructuur), een weergave van "Data", gaat van een regio naar haar stations en spanningsniveaus.

Je collega's van het kaartsysteem zeggen niet "T1". Zij zeggen "4711". Onder "Import and export" kun je voor elk systeem een lijst met zulke namen laden. Dan vindt de zoekfunctie de transformator ook als 4711, en zijn pagina toont beide namen. De lijst vertelt je nog meer: een naam zonder object is een gat tussen de twee systemen.

De pagina van een object voegt de [profielen](./profiles) weer samen. De eerste tabel, meestal "Core Equipment", komt uit het profiel dat het object maakt, en de andere voegen waarden toe. Naast elke waarde staat een trefwoord zoals EQ of SSH. Namen met een stippellijn hebben een beschrijving uit het schema. Aan het einde zie je welke objecten naar dit object verwijzen.

"Diagrams and map" toont dezelfde objecten als plaatje, als de data [DL of GL](./exchange#a-drawing-and-a-map) bevat. Met "Make a diagram" krijg je een nieuw schema uit de verbindingen in de data.

## Wijzigen en opslaan {#change-and-save}

*Het probleem: een half afgemaakte wijziging mag de anderen niet storen.*

Open als `mona` een lijn en kies "Edit". Je werkt nu in een eigen kopie. Verander de weerstand en kies "Add to your changes". De oude waarde blijft zichtbaar naast de nieuwe. Wijkt de nieuwe sterk af, dan krijgt ze een markering. Een komma op de verkeerde plaats is een fout die iedereen een keer maakt. Verander zoveel objecten als je nodig hebt. Voor veel dezelfde wijzigingen gaat "Edit the table" sneller. Voor honderden objecten [gebruik je een spreadsheet](#work-with-a-spreadsheet).

Bestaat iets nog niet? Terwijl je bewerkt, heeft de pagina van een station de lijst "Add a part" (een onderdeel toevoegen). Kies wat je nodig hebt, bijvoorbeeld een spanningsniveau. Het nieuwe object is dan al aan zijn station gekoppeld.

De kop toont nu op elke pagina "Your changes" (jouw wijzigingen) met hun aantal. Met een login vind je ze ook in een andere browser terug. Kies deze link als je klaar bent. De pagina "Your changes" toont elk gewijzigd object. Je kunt elk daarvan terugdraaien, of "Discard …" kiezen om alles weg te gooien. Ben je tevreden, schrijf dan een bericht en kies "Save". Alle wijzigingen samen worden één commit.

Alleen een modelmanager kan `main` veranderen. De wijzigingen van `mona` gaan dus naar een nieuwe branch, en de pagina stelt er een naam voor. Een [branch](./parallel-plans#do-it-every-day) is een lijn van versies met een naam, naast `main`.

Wat als iemand dezelfde waarde heeft veranderd voordat jij opsloeg? De server slaat niets op en toont de twee kanten. Jij kiest de juiste waarde. Dit is de [drieweg-merge](./parallel-plans#put-the-changes-together), met een mens voor het moeilijke deel.

Heb je in één stap een fout gemaakt? De pagina "History" toont elke stap voordat je opslaat, en daar kun je de nieuwste stappen helemaal terugdraaien. Een opgeslagen commit blijft in de geschiedenis, omdat andere gebruikers er misschien mee werken. Kies "Undo" ernaast: de pagina toont eerst wat het terugdraaien verandert, en maakt dan een nieuwe commit met de omgekeerde wijzigingen. Heeft een latere commit dezelfde waarde veranderd, dan beslis jij welke waarde de juiste is.

## Werken met een spreadsheet {#work-with-a-spreadsheet}

*Het probleem: tweehonderd nieuwe belastingen staan in een lijst, en niemand wil tweehonderd formulieren invullen.*

Open een type onder "Data" en kies "Show as a table". De groep "CSV file" verbindt deze tabel met je spreadsheet:

1. Kies "Export as CSV". Zijn er nog geen objecten van dit type? Neem dan "Empty CSV file": dat heeft alle kolommen die het schema kent.
2. Verander het bestand in je spreadsheet.
3. Kies "Edit the table", en daarna "Import a CSV file".

Wat je in het bestand schrijft, bepaalt wat er gebeurt:

| Je wilt | Schrijf |
|---|---|
| Een waarde veranderen | De nieuwe waarde in de cel |
| Een waarde verwijderen | Niets: maak de cel leeg |
| Een object toevoegen | Een nieuwe regel met een lege `Identifier` |
| Een object verwijderen | `delete` in de kolom `Action` |

Een regel die je uit het bestand haalt, verwijdert niets. Je kunt dus alleen de tien regels bewaren die je interesseren.

Een nieuwe belasting moet bij een spanningsniveau horen. Je kunt de naam van het niveau schrijven in plaats van zijn identificatie, als maar één niveau zo heet. De kolommen die met "Name of" beginnen, zijn er alleen om je te helpen bij het lezen. De import negeert ze.

Schrijft je spreadsheet `0,5` en niet `0.5`? Kies dan "Decimal comma" (decimale komma) voor de export en voor de import. De pagina weigert dan een getal zoals `1.500`. Is dat anderhalf, of vijftienhonderd? Een gok zou in de helft van de gevallen fout zijn.

Voordat er iets verandert, zie je een voorvertoning: hoeveel objecten nieuw, gewijzigd, verwijderd of gelijk zijn, en elke wijziging in een tabel. Is er één cel fout, dan wordt er niets geïmporteerd, en de pagina noemt de regel en de kolom ervan. "Add to your changes" zet alles in één stap in je eigen kopie.

Wees voorzichtig met een bestand dat nieuwe regels bevat. Importeer je het een tweede keer, dan krijg je dezelfde belastingen twee keer. De pagina waarschuwt je. Wil je de nieuwe belastingen later veranderen, exporteer de tabel dan opnieuw: nu hebben ze identificaties.

## Valideren {#validate}

*Het probleem: een waarde kan het juiste type hebben en toch onzin zijn.*

Ga naar "Validation", kies een regelset, en kies dan "Validate the data". Een **regelset** (rule set) is een groep [SHACL-shapes](./validate-the-breakers) voor één taak. Het rapport groepeert de bevindingen, en vanuit elke bevinding ga je naar het bijbehorende object.

De demo heeft een paar voorbeeldregels. Een daarvan zegt dat een grenswaarde voor korte tijd niet lager mag zijn dan de permanente. Je kent dit probleem uit [Getallen die liegen](./numbers#is-the-line-overloaded).

Op de pagina "Rules" voegt een modelbeheerder de shapes van ENTSO-E of andere shapes toe. Daar kies je ook wanneer een regelset draait. Dat kan op de achtergrond, of de regelset kan een actie tegenhouden als hij een fout vindt.

Een rapport zonder bevindingen betekent niet dat het net klopt. Het betekent dat [deze regels](./validity) niets hebben gevonden.

## Kwaliteitspoorten {#quality-gates}

*Het probleem: "Is het net goed genoeg?" Goed genoeg waarvoor?*

Een net zonder kortsluitdata is waardeloos voor een beveiligingsstudie, en toch perfect voor een loadflow. Eén antwoord voor alle doelen is dus niet genoeg. Een **kwaliteitspoort** (quality gate) beantwoordt de vraag voor één doel. Het is een regelset met een kenmerk, bijvoorbeeld "Ready for power flow" (klaar voor de loadflow).

De pagina's "Start", "Validation", "Your changes", "Review" en de pagina van een commit tonen elke poort met een van deze antwoorden:

| Status | Wat hij je vertelt |
|---|---|
| ✔ Passed (geslaagd) | De regels van deze poort vonden niets dat je tegenhoudt. De pagina vertelt ook hoeveel sets shapes er hebben gedraaid, en hoeveel regels uit staan. |
| ✖ Not passed (niet geslaagd) | Een regel vond een probleem, een regel gaf een fout, of er ontbreekt data die nodig is. Dat kan ook een boundary zijn waar je EQ naar verwijst en die niemand heeft geïmporteerd. |
| ▲ Out of date (verouderd) | Er is een rapport, maar de data of de regels zijn daarna veranderd. |
| ○ Not examined (niet onderzocht) | Niemand heeft deze data gevalideerd, of er zijn geen regels voor. |
| … Running (bezig) | Wacht even. |
| – You cannot read all data of this gate (je kunt niet alle data van deze poort lezen) | Een deel van de data is voor jou verborgen. Dus kan niemand je beloven dat alles goed is. |

"Validate" onderzoekt alle poorten zonder actueel antwoord. Bevat je dataset meer dan één net? Dan heeft elk net zijn eigen regel. Heeft hij veel tijdstippen? Open dan op de pagina "Validation" "All authorities and times" om ze allemaal te zien.

### Een poort maken {#make-a-gate}

Je hebt hiervoor het recht "Rules" nodig. Een modelbeheerder heeft het altijd, en kan het op de pagina "Permissions" aan jouw rol geven. Ga naar "Rules". Onder de regelsets staan twee ontwerpen: één voor een loadflow en één voor een kortsluitberekening. Een ontwerp kiest de shapes in je dataset op basis van hun profielen. Het weet niets van je werk, en het doet niets voordat je het opslaat. Bekijk het zoals een voorstel van een nieuwe collega.

In het begin wacht een poort uit een ontwerp op jou: ze heeft pas een nieuw antwoord nadat iemand "Validate" kiest. Wil je het antwoord na elke wijziging zien? Open de instellingen van de poort, en zet "Each commit on a branch" op "in the background" (op de achtergrond). De server doet het werk dan terwijl jij verdergaat.

Heeft de dataset geen shapes voor de profielen die nodig zijn, dan vertelt de pagina je welke ontbreken. De paar regels van de demo zijn daar een voorbeeld van. Voeg dan eerst de shapes van ENTSO-E toe.

### Als een regel te streng is {#when-a-rule-is-too-strict}

Gepubliceerde regels zijn voor iedereen. Soms houdt een ervan je tegen om een reden die voor jou niet telt. Verander het bestand niet. Geef de regel in jouw poort een **eigen ernst** (severity):

- Voor één regel open je een rapport. Naast elke groep bevindingen staat een veld met de ernst. Kies een andere, schrijf waarom, en sla op.
- Voor veel regels open je de regelset op de pagina "Rules". Filter de lijst, kies de regels, en stel voor allemaal de ernst in.

Met "Warning" (waarschuwing) en "Info" blijven de bevindingen zichtbaar, maar ze houden niets tegen als de poort alleen op overtredingen let. "Off" (uit) gaat verder: de server kijkt niet eens. Dan blijft een probleem onbekend. Daarom vertelt de poort altijd hoeveel regels uit staan, en noemt het rapport ze bij naam.

Je moet een reden geven, en elk rapport toont die naast de gepubliceerde ernst, met jouw naam. Over twee jaar vraagt iemand waarom deze regel niet telt. Misschien ben je dat zelf.

Heb je een strengere en een soepelere variant nodig? "Copy" maakt een tweede poort met dezelfde ernst voor elke regel.

## Een tweede persoon laten meekijken {#ask-a-second-person}

*Het probleem: niemand vindt zijn eigen fouten.*

Nadat `mona` in haar nieuwe branch heeft opgeslagen, ziet ze de pagina "Review" (beoordeling). Die geeft een lijst van alle wijzigingen van de branch. De titel staat er al, overgenomen uit haar bericht. Ze kiest "Ask for a review". Dat maakt een **wijzigingsset** (change set): een voorstel met een status en een geschiedenis van opmerkingen.

Nu is `max` aan de beurt. De wijzigingsset wacht op zijn pagina "Start". Hij leest de wijzigingen en heeft twee keuzes:

- "Approve and merge" (goedkeuren en mergen) brengt de wijzigingen naar `main`.
- "Reject" (afwijzen) stuurt ze terug. Daar hoort een opmerking met de reden bij.

Verandert `mona` ondertussen haar branch, dan zegt de pagina dat. Niemand keurt iets goed wat hij niet heeft gezien.

## Het net van de toekomst plannen {#plan-the-grid-of-the-future}

*Het probleem: een nieuw station is over drie jaar klaar. Zijn data moet nu al bestaan, maar niet in het net van vandaag.*

Een **project** is een plan met een streefdatum en een eigen branch. Ga naar "Projects" en kijk naar de tijdlijn van de demo. De tabel vergelijkt elk project met de andere data. Twee van de kolommen:

- "Parent": heeft iemand dezelfde data in `main` veranderd?
- "Other projects" (andere projecten): veranderen twee plannen dezelfde objecten? In de demo geven twee projecten het station Alfavik een verschillende naam. Open er een van: de pagina vertelt wie het eens moet worden, en hoe je het conflict kunt oplossen.

Kies "New project" voor een eigen plan. Het krijgt een nieuwe branch, of je kiest een branch die je wijzigingen al bevat. "Open the data of the project" leidt naar zijn branch, en daar bewerk je zoals altijd. Krijgt `main` een nieuwer model, gebruik dan "Use the newest data of the parent". Een modelmanager keurt het goed met "Agree to the project", en merget het later, als het plan werkelijkheid wordt.

En hoe ziet het net er op een bepaalde dag uit? Vul onder "Future grid" (toekomstig net) een datum in en kies "Calculate". De server voegt alle goedgekeurde projecten tot die datum toe aan `main`. Je kunt ook de projecten meenemen die alleen nog gepland zijn. Het resultaat is een net dat je kunt openen en valideren, maar in `main` verandert er niets. De pagina noemt ook elk project dat niet paste, met de reden.

De server wist dit net na enige tijd. Heb je het langer nodig, gebruik dan "Keep this grid": het krijgt een eigen branch en een eigen scenariotijdstip. Dan kun je het doorrekenen en naar iemand sturen, zoals elk ander model.

## Het net aan tijdreeksen koppelen {#connect-the-grid-with-time-series}

*Het probleem: de prognose noemt het `PLAN.NORTH.P`, het net noemt het G1, en maar één collega weet dat die bij elkaar horen.*

Plannen, prognoses en metingen staan meestal in een andere database. Hun reeksen hebben eigen namen. Een **mapping** legt vast welke reeks bij welke waarde in het net hoort. In cimnemom is dat gewone data, met het trefwoord `TSM`. Je bewerkt haar dus, laat haar beoordelen en ziet haar geschiedenis, net als bij een lijn of een belasting.

Een modelbeheerder bereidt dit één keer voor. Op de pagina "Datasets and branches" staat onder "Profiles from cimnemom" een regel voor `TSM`. Eén knop voegt het profiel en zijn regels toe. Daarna heeft het menu de pagina "Time series" (tijdreeksen).

Een mapping heeft drie soorten objecten:

| Object | Wat het vertelt | Voorbeeld |
|---|---|---|
| Provider (leverancier) | Welk systeem de reeks heeft | `PLANS`, in de groep `forecast` |
| Series (reeks) | De exacte naam in dat systeem | `PLAN.NORTH.P` |
| Target (doel) | Welke eigenschap van welk object de waarde krijgt | Het werkzame vermogen van G1 |

Een doel kan een deel van een reeks nemen. Geldt één plan voor een centrale met twee gelijke machines, dan krijgt elke machine het aandeel 0,5. De factor verandert de eenheid of het teken. Een plan met positieve getallen voor productie heeft de factor −1 nodig, want in CIM is [productie negatief](./numbers#the-sign-is-a-direction).

De pagina "Time series" stelt dan de nuttige vragen. Wat klopt er niet? Een reeks met de aandelen 0,5 en 0,4 verliest een tiende van haar vermogen. Wat ontbreekt er? Voor elk type zie je hoeveel objecten een reeks hebben, en hoeveel vermogen er geen heeft. Kies een regel, en het grootste gat staat bovenaan. "Connect" opent er een nieuw doel voor.

Er is een tweede weg: het formulier van een belasting of een machine heeft het onderdeel "Values from series" (waarden uit reeksen). Zo komen een nieuwe machine en haar plan samen het net in, in één commit.

Een object zonder reeks is niet altijd een fout. Maar een machine van 500 MW die niemand heeft gepland, is een vraag waard.

::: info Nog niet compleet
cimnemom leest de waarden nog niet uit de andere database. Vandaag is de mapping documentatie die een computer kan controleren.
:::

## Iets proberen zonder risico {#try-something-without-a-risk}

*Het probleem: "wat als"-vragen hebben veel wijzigingen nodig die niemand wil bewaren.*

Een **studie** (study) is een aparte kopie van de data voor een periode. Het is een eigen dataset. Ga naar "Studies", vul een naam, een begin en een einde in, en kies "Make the study". Je kunt haar beperken tot enkele modelverantwoordelijken (authorities), en je kunt profielen weglaten.

Verander wat je wilt. De studie heeft geen invloed op haar bron, en nieuwe data in de bron heeft geen invloed op de studie. "Compare" (vergelijken) toont wat je sinds het begin hebt veranderd, of wat er anders is in een tweede studie. Op de pagina "Compare" vind je dat onder "Studies".

Verwijder je een object in een studie, dan verdwijnen zijn waarden ook op alle andere tijdstippen, bijvoorbeeld zijn vermogen in elk uur. Voordat je "Delete" kiest, toont de pagina om hoeveel waarden en tijdstippen het gaat. Eén keer "Undo" haalt alles terug. De resultaten van berekeningen blijven staan, ook die op het gekozen tijdstip, maar de server weet dat ze verouderd zijn. Reken opnieuw om nieuwe te krijgen.

Wanneer gebruik je dus wat?

| Je wilt | Gebruik |
|---|---|
| Het net van vandaag corrigeren of veranderen | Een branch en een beoordeling |
| Een wijziging voor een latere datum voorbereiden | Een project |
| Andere aannames proberen voor een dag of een week | Een studie |

## Zien welke versies bij elkaar horen {#see-which-versions-belong-together}

*Het probleem: "neem van elk profiel het nieuwste bestand" [geeft een onjuist beeld](./model-header#the-result-that-is-too-old).*

Een dataset kan veel netten, uren en versies bevatten. De **context** is het deel dat nu voor jou geldt. De balk boven elke pagina met data toont de modelverantwoordelijken en het scenariotijdstip, en je kunt ze daar veranderen. De server doet dan dit:

1. Hij neemt de nieuwste invoer voor dit tijdstip, bijvoorbeeld EQ en SSH.
2. Hij volgt de verwijzingen daarvan naar de andere modellen die nodig zijn, zoals de boundary.
3. Hij voegt een resultaat toe, zoals TP of SV, maar alleen als het uit precies deze invoer is gemaakt.

Verander je een belasting, dan verdwijnt de oude SV uit de context. Dat is geen fout. Het is een spanning voor een [toestand die niemand meer aanneemt](./power-flow#a-result-has-an-expiry-date). De pagina waarschuwt je dan: "The data is not complete." (de data is niet compleet). De link "Show the reasons" opent de pagina "Context". Die toont de gekozen modellen, de modellen die zijn weggelaten, de modellen die ontbreken, en waarom.

Wil je het oude resultaat met zijn oude invoer zien? Kies daar "Start from the newest SV". De server begint dan bij het resultaat en neemt precies de versies die daarvoor zijn gebruikt.

## Een loadflow berekenen {#calculate-a-power-flow}

*Het probleem: de data is veranderd, en het resultaat past er niet meer bij.*

Ga naar "Calculations". Kies één net en een tijdstip, en bekijk de parameters. De gebruikelijke waarden zijn een goed begin. Kies dan "Calculate the power flow". De berekening draait in een apart programma, een **module**. cimnemom komt met een module voor PowSyBl, een opensourcebibliotheek voor netberekeningen. De beheerder van de server kan een tweede module toevoegen, voor [Sparlectra](https://github.com/Welthulk/Sparlectra.jl). Dan kun je hetzelfde net met beide berekenen en de resultaten vergelijken.

Is de berekening [geconvergeerd](./power-flow#did-it-converge), dan lees je: "The power flow has a solution." (de loadflow heeft een oplossing). De grote getallen daaronder beantwoorden de volgende vraag: is het net veilig? De tabel "Violated limits" (overschreden grenswaarden) noemt dan elke lijn die te veel transporteert, en elke spanning buiten haar grenzen.

Kies "Show" in een rij, en je ziet het object op een schema, met kleuren voor de belastingsgraad. Heeft je data geen schema van dit station? Dan tekent de pagina er een uit de data.

In het begin is het resultaat alleen voor jou zichtbaar.

- "Open the result" toont het op alle gebruikelijke pagina's.
- "Adopt it into …" (overnemen in) brengt het naar je wijzigingen, je branch of een nieuwe branch.
- "Discard" gooit het weg.

De duur, de parameters en andere getallen staan onder "Details".

Wil je de [uitval van afzonderlijke elementen](./power-flow#what-if-a-line-fails) onderzoeken, kies dan "Outages (N-1)" als berekening. Het resultaat is een lijst met de ernstigste uitvalsituaties eerst. Het verandert geen data. Terwijl de module werkt, toont een balk hoeveel uitvalsituaties klaar zijn.

Is er geen oplossing, dan toont de pagina de reden. Heeft de data veel scenariotijdstippen, dan kan één berekening er enkele of allemaal omvatten. Eén mislukking houdt de andere tijdstippen niet tegen.

Na een loadflow voor veel tijdstippen is de tweede vraag: hoe lang? Een lijn in de grafiek toont de hoogste belastingsgraad op elk tijdstip. Daaronder heeft elk object met een overschreden grenswaarde balken van het begin tot het einde van het probleem, met de slechtste waarde. De tabel met de tijdstippen begint met het slechtste, en niet met middernacht. Klik op de lijn, of beweeg met de pijltoetsen, en open het net op dat tijdstip.

Eén waarschuwing. Heeft een tijdstip meer dan 50 problemen, dan staan alleen de grootste in de lijst. De pagina zegt dan dat de balken niet compleet zijn.

En wat zit er *dicht bij* zijn grens? Een object zonder balk kan nog steeds op 99% zitten. Onder de balken geeft "Highest loadings" (hoogste belastingsgraad) een lijst van de bedrijfsmiddelen van boven naar beneden, ook onder 100%. "Voltages" (spanningen) en de verliezen staan er ook. Je hebt hier geen eigen berekening voor nodig: de pagina "Loadings and voltages" leest dezelfde waarden uit de data, ook als de resultaten met een bestand van iemand anders kwamen. Geen resultaat voor een tijdstip, of alleen een oud? De pagina vertelt je welke tijdstippen dat zijn. Geen overschreden grenswaarde en geen resultaat zijn heel verschillende dingen. Om dezelfde reden telt de pagina de objecten die ze niet kon vergelijken, bijvoorbeeld een lijn zonder vermogensstroom in het bestand.

Een hele dag kost wat tijd, en je hoeft niet op deze pagina te wachten. Het tabblad "Your calculations" geeft een lijst van alles wat je hebt gestart, in alle datasets: wat wacht, wat loopt, wat mislukt is en waarom. Je kunt een berekening daar ook stoppen, bijvoorbeeld omdat je de verkeerde dag had gekozen.

### Zou een tweede transformator helpen? {#would-a-second-transformer-help}

In de demo noemt de tabel de transformator CT31_T401 van Svedala, met meer dan 100% van zijn grenswaarde. Open hem, kies "Make a copy", en vul een naam in. De pagina geeft een lijst van wat erbij hoort: twee terminals, twee zijden, twee sets grenswaarden. Ze krijgen allemaal nieuwe identificaties, en de kopie heeft dezelfde verbindingen. Dat is wat "parallel" in de data betekent. Reken opnieuw: de overbelasting is weg.

Dit alles gebeurt in je eigen kopie van de data. Is het idee goed, sla het dan op in een nieuwe branch. Maak daarna een [project](#plan-the-grid-of-the-future) met deze branch. Zo niet, gooi het weg.

### Waar is plaats voor een zonnepark? {#where-is-space-for-a-solar-park}

Iemand wil 20 MW aansluiten. Waar kan het net dat aan? Kies "Capacity for connections" (capaciteit voor aansluitingen) als berekening, en "GENERATION" (productie) als nieuwe aansluiting. De module probeert elk spanningsniveau: ze voegt vermogen toe tot de eerste lijn, transformator of spanning buiten haar grenzen komt. De tabel toont de vrije capaciteit in megawatt, en wat je tegenhoudt.

Meestal is dat een lijn, een transformator of een spanning. "Also without the connection" (ook zonder de aansluiting) betekent dat de grenswaarde vandaag al wordt overschreden, en dat jouw park het erger maakt. Er kunnen andere redenen zijn:

- **De generatoren hebben geen reserve meer.** Iemand moet het vermogen voor een nieuwe belasting leveren. Zitten alle generatoren op hun maximum, dan is de plaats zelf niet het probleem.
- **Geen oplossing met meer vermogen.** De berekening vindt geen toestand van het net met meer vermogen. Kijk naar de spanningen in de buurt van deze plaats.
- **Het grootste onderzochte vermogen.** De zoektocht eindigde bij de waarde die je hebt ingevuld. De plaats kan dit vermogen aan, en mogelijk meer.

Een net zonder grenswaarden in zijn data geeft altijd het grootste onderzochte vermogen. Dat is geen goed nieuws, dat is ontbrekende data. De getallen zijn ook niet tot op de laatste megawatt nauwkeurig: de zoektocht eindigt zodra ze binnen 2% zit.

Lees de getallen met zorg. Elk getal gaat ervan uit dat niemand anders iets aansluit. Twee parken die elk op zichzelf passen, passen samen misschien niet. En alle elementen zijn in bedrijf: met één [uitgevallen lijn](./power-flow#what-if-a-line-fails) is er minder ruimte.

### Wat is er veranderd sinds het vorige uur? {#what-changed-since-the-last-hour}

De berekening van gisteren had een oplossing, en die van vandaag heeft er geen. Ga naar "Compare" en kies de twee tijdstippen onder "Versions and times". De eerste tabel noemt elke eigenschap die verschilt: het werkzame vermogen van 73 belastingen, bijvoorbeeld, met een som van +2.084 MW. Kies de regel, en de grootste wijzigingen staan bovenaan. Daar eindigt de zoektocht meestal.

Dezelfde pagina vergelijkt twee versies, of de resultaten van twee berekeningen. Verander één parameter, reken opnieuw, en kies "Compare the result".

### Waar de getallen vandaan komen {#where-the-numbers-come-from}

De geschiedenis bewaart de module, haar versie, de parameters die je hebt veranderd, en de versie van de invoer. Dus kun je volgend jaar nog zeggen waar de getallen vandaan komen.

## Het routinewerk aan een workflow overlaten {#let-a-workflow-do-the-routine}

*Het probleem: kopiëren, valideren, berekenen. Elke ochtend dezelfde drie stappen, en altijd wordt er een vergeten.*

Een **workflow** is een lijst van stappen die de server voor je doet. Je start hem en sluit de browser. De server gaat door, ook na een herstart. Je vindt de workflows op de pagina "Workflows".

Er zijn twee soorten, omdat de twee soorten data verschillen:

| Data | Wat de workflows ervan kunnen |
|---|---|
| Stamgegevens (master data): het net zonder een eigen dag | Ze valideren, op `main` of op de branch van een project |
| Een studie: een kopie voor een periode | De kopie maken, haar valideren, en loadflows, uitvalsituaties of vrije capaciteit berekenen |

Je ziet alleen de workflows die bij je dataset passen. Zo kan niemand per ongeluk een loadflow met stamgegevens berekenen. Daar zit geen belasting in die bij een tijdstip hoort.

Een nieuwe dataset heeft geen workflows. Laat in de demo `ada` de pagina openen en "Example for master data" en "Example for studies" kiezen. Haar browser slaat twee kleine JSON-bestanden op. "Add definitions" (definities toevoegen) brengt ze terug in de dataset. Verander ze eerst nog, als je wilt. Klopt er iets niet, dan wordt er niets opgeslagen, en een tabel noemt elk probleem met de stap erbij.

Meld je nu aan als `mona` en maak een studie. Het formulier heeft een nieuw veld "After the copy" (na de kopie), en de workflow is al gekozen. Kies de modelverantwoordelijke van het resultaat en kies "Make the study". Je komt op de pagina van de **run**: één uitvoering van de workflow. Elke stap vertelt je wat hij doet, hoe lang hij nodig heeft en wat hij heeft gevonden, met een link naar zijn commit, zijn rapporten of zijn berekening. Tot de run klaar is, herinnert elke pagina van de studie je eraan dat de data nog kan veranderen.

### Als een run mislukt {#when-a-run-fails}

Een run stopt bij de eerste stap die mislukt, en vertelt je waarom. Meestal ligt het aan de data. Een loadflow is niet veel waard als een lijn een negatieve weerstand heeft.

Corrigeer de data en kies "Continue" (doorgaan). De stappen die klaar waren, blijven klaar, en de andere gebruiken je gecorrigeerde data. Wil je een stap herhalen die gelukt was? "Do again" start hem, samen met alles wat erna komt. Voordat er iets start, zie je de lijst van deze stappen.

"Continue" bewaart wat je aan het begin hebt ingevuld. Heb je de verkeerde modelverantwoordelijke gekozen, kies dan "Start a new run with different inputs". Het formulier bevat je oude waarden nog, en de studie blijft dezelfde.

"All runs" toont de runs van alle datasets die je kunt zien. Je eigen runs kun je daar annuleren. De data van de stappen die klaar zijn, blijft.

## Het resultaat naar iemand sturen {#send-it-to-somebody}

*Het probleem: de ontvanger moet precies weten wat je hebt gestuurd.*

Ga naar "Import and export" en kijk naar "Export". Kies de modelverantwoordelijken en het tijdstip, en kies dan "Export models". Je krijgt een archief met CIMXML-bestanden voor alle modellen van de context. Heeft de data veel scenariotijdstippen, dan kun je een hele dag kiezen: één archief bevat dan alle uren.

Sommige data is alleen voor je eigen collega's, bijvoorbeeld de namen van interne systemen. De beheerder van de server kan zulke profielen als intern markeren. Een export laat ze dan weg, en de pagina noemt ze. Mag de ontvanger deze data hebben? Kies haar dan voor dit bestand. De volgende export laat haar weer weg.

Voor alle uren van een studie ga je naar "Studies" en kies je "Export …". Jij beslist over omvang en zekerheid. Volledige modellen geven het grootste bestand, maar elk uur werkt zonder de andere. Is elk uur het verschil met het uur ervoor, dan is het bestand meestal het kleinst, maar één verloren uur maakt alle uren daarna onbruikbaar. Verschillen met het eerste uur zitten ertussenin: alleen het eerste uur van elke modelverantwoordelijke mag niet verloren gaan.

Pas een export geeft een gewijzigd model een nieuwe identificatie en een nieuw versienummer. Je twintig kleine commits daarvoor gaan niemand iets aan. Is er niets veranderd, dan krijg je dezelfde modellen opnieuw, met dezelfde identificaties.

Met "Only the differences from an earlier version" (alleen de verschillen met een eerdere versie) krijg je [verschilmodellen](./differences). Stuur je data naar meer dan één plaats? Vul dan bij elke export de naam van de ontvanger in. De server onthoudt dan wie wat heeft, en een bestand bevat precies wat deze ontvanger niet heeft. Is er onderweg een bestand verloren gegaan? Kies dan de laatste export die is aangekomen. Eén bestand brengt de ontvanger naar de nieuwste versie, en alles wat je later stuurt, past weer. Gebruik je liever een andere RDF-database, kies dan JSON-LD of Jelly als formaat.

## De demo stoppen {#stop-the-demo}

```sh
docker compose -f compose.demo.yaml down
```

Je wijzigingen blijven bewaard voor de volgende start. Met de optie `--volumes` wist het commando ze ook.

*Bron: de [documentatie van cimnemom](https://github.com/arne-bdt/cimnemom/tree/main/docs). De ideeën van versies, wijzigingssets en projecten staan ook in de ENTSO-E CIM-based Network Model Management Implementation Guide, versie 1.0.*
