---
original: "1d90ff55a065"
---

# Werken met cimnemom

**cimnemom wordt op dit moment opnieuw gebouwd; deze pagina gaat nog over de eerste versie.**

In dit boek gaat het over versies, merges, contexten en verouderde resultaten. Voor [cimnemom](https://github.com/arne-bdt/cimnemom), de server die bij het boek hoort, is dat allemaal dagelijks werk. Op deze pagina krijg je een rondleiding door de webinterface. Die mag je gerust overslaan: de rest van het boek begrijp je ook zonder.

Het project is nog jong, en je kunt er nog niet je dagelijkse werk op bouwen. Doe de rondleiding dus met voorbeelddata. De webinterface is in het Engels. Daarom staan de namen van knoppen en menu's hier ook in het Engels.

## De demo starten {#start-the-demo}

Je hebt Docker met Compose en een kopie van de [repository](https://github.com/arne-bdt/cimnemom) nodig. Dit commando bouwt en start alles. Heb de eerste keer wat geduld.

```sh
docker compose -f backup/compose.demo.yaml up --build --wait
```

Open `http://localhost:8080`. De demo heeft twee datasets, en je hebt ze allebei nodig:

| Dataset | Wat erin zit |
|---|---|
| `demo` | **Stamgegevens** (master data): hoe de netten van Svedala en Belgovia in elkaar zitten, plus drie projecten die daar iets aan veranderen. Geen belastingen, geen tijdstippen. |
| `demo-study` | Een **studie** van die netten: de belastingen, de opwekking en de spanningen in één zomernacht. Hier kun je rekenen. |

Er zijn ook een paar regels en vier gebruikers. Hun wachtwoorden staan in de [README](https://github.com/arne-bdt/cimnemom/blob/main/backup/docs/first-system.md#try-the-demo).

| Gebruiker | Rol | Tijdens deze rondleiding |
|---|---|---|
| `uma` | Model user (modelgebruiker) | Leest |
| `mona` | Modeler (modelleur) | Verandert data in branches, en vraagt om een beoordeling |
| `max` | Model manager (modelmanager) | Keurt wijzigingen voor de branch `main` goed |
| `ada` | Model administrator (modelbeheerder) | Beheert schema's, regels, datasets en rechten |

Log in als `mona`. In een privévenster kun je tegelijk ook `max` zijn.

::: warning De demo en de voorbeelden van dit boek
De demo heeft een login, en dit boek stuurt nooit een wachtwoord of een token. **Mijn endpoint gebruiken** werkt dus niet met de demo. Om [vragen te stellen aan je eigen net](./own-data), start je cimnemom zonder login op je computer.
:::

## De weg vinden {#find-your-way}

In het menu staan de pagina's gegroepeerd per soort werk. Boven elke pagina kies je de **Dataset** en de **Version** (versie). "Current data (main)" is de versie die alle gebruikers delen. De andere versies zijn genoemd naar projecten en wijzigingen, met de naam van de branch tussen haakjes. Onder de knop "?" vind je uitleg bij de pagina, met een link naar een hoofdstuk van dit boek.

Wat er verder in de balk staat, hangt af van het type dataset:

- **Bij stamgegevens** lees je "Today" (vandaag). Een station ziet er om vier uur niet anders uit dan om drie uur, dus een tijdstip hoef je niet te kiezen. Een latere datum kan wel: dan zie je [het net van de toekomst](#plan-the-grid-of-the-future).
- **Bij een studie** zie je het tijdstip met de tijdzone, en de stamgegevens waar de studie uit komt. De gewone versie heet hier "Study data (main)".

De weg kwijt? Ga naar "Start". Daar zie je hoeveel stations, lijnen en belastingen het net heeft, je openstaande werk, de beoordelingen die op je wachten, de problemen in de data en de laatste wijzigingen.

## Je data inladen {#bring-in-your-data}

*Het probleem: een CIMXML-bestand zegt niet welke waarden getallen zijn, en modellen zijn van elkaar afhankelijk.*

In de demo is deze stap al gedaan. Voor je eigen net gebruik je een installatie zonder login, waar je alle rechten hebt. Ga naar "Datasets", in het menu onder "Manage", voor de eerste drie stappen, en naar "Import and export" voor de andere:

1. **Een dataset.** Vul een naam in, kies het type "Master data" (stamgegevens) en klik op "New dataset". Dat is een container met een eigen geschiedenis.
2. **Schema's.** Klik op "Add schemas" en neem de RDFS-bestanden van je profielen van [ENTSO-E](https://github.com/entsoe/CGMES-AP). Dat is het [woordenboek](./dictionary): daar haalt de server de types en eenheden vandaan.
3. **Profielen.** Wat er in de stamgegevens hoort, bepaal jij en niet de server. De tabel "Profiles" stelt per profiel twee vragen. Staat het in de stamgegevens? En waarvoor geldt één bestand in een studie: de hele studie, een dag, een uur, een kwartier, of alleen precies dat ene tijdstip? Meestal staat EQ in de stamgegevens en geldt het voor de hele studie, terwijl SSH alleen in studies voorkomt.
4. **Gemeenschappelijke data en boundaries.** Dat zijn de objecten die [alle netten delen](./boundaries).
5. **Netten.** EQ, en alle andere bestanden die in de stamgegevens horen.
6. **Een studie.** SSH, TP en SV vertellen hoe het net er op een bepaald moment bij staat. Die horen in een studie.

Zit bij jou alles in één ZIP-archief? Dat kan gewoon zo blijven. De pagina herkent de bestanden die niet in de stamgegevens horen, importeert nog niets en vraagt wat je wilt. Klik op "Import only the files for the master data" (alleen de bestanden voor de stamgegevens importeren). Daarna haal je de rest met "Import this file into a study" naar een studie. Het formulier voor de nieuwe studie gaat open, en je archief en de juiste dagen zijn al ingevuld. Was je in de tabel een profiel vergeten? Dan stelt de pagina de vraag hier alsnog, en gaat het importeren daarna gewoon verder.

En als een bestand pas voor volgend jaar bedoeld is? Dan vraagt de pagina: "Does this file contain a planned change?" (Staat er een geplande wijziging in dit bestand?) De stamgegevens laten altijd het net van vandaag zien. Zeg je ja, dan gaat het bestand dus naar een [project](#plan-the-grid-of-the-future).

Stap 4 en 5 doe je met "Import models". Kijk eerst naar het veld "Content" (inhoud). Normaal staat daar "as the header tells": de server gaat dan af op de header. Dat kan misgaan bij een CGMES 3.0-boundary met de oudere header `md:FullModel`, want die lijkt soms op een net. Kies voor zo'n bestand zelf "boundary", en voor gemeenschappelijke data met deze header "common data".

Elk bestand of archief wordt één **commit**: een versie met een auteur, een tijd en een bericht. Er wordt niets overschreven. Op de pagina "History" staan alle commits, en op "Models" zie je welk model er voor welk tijdstip is.

**Wanneer mag je je bestanden wissen?** De pagina toont de status van elk bestand. Zodra de server het heeft gelezen, is het *readable* (leesbaar): jij en je collega's kunnen al met de data werken, terwijl de server alles nog naar zijn schijf schrijft. Pas bij *saved* (opgeslagen) overleeft de data ook een stroomuitval. Bewaar je bestanden dus tot dat moment. Je kunt de pagina ondertussen verlaten, maar wacht daarmee tot de server alle bestanden heeft ontvangen.

Soms mislukt het opslaan, bijvoorbeeld als de server op het verkeerde moment stopt. De data verdwijnt dan weer en het bestand krijgt de status *not saved* (niet opgeslagen). De pagina vertelt je waarom, en je startpagina herinnert je er een week lang aan. Zodra je dezelfde bestanden opnieuw stuurt, is die herinnering weg. Zitten er foute bestanden in je ZIP-archief? Dan wordt er niets geïmporteerd, en zie je in een tabel wat er met elk fout bestand aan de hand is.

Stel dat twee collega's elk een [verschil](./differences) sturen, en allebei van dezelfde versie zijn uitgegaan. Meestal geldt dan "het laatste bestand wint", en verdwijnt het werk van de eerste zonder dat iemand het merkt. Hier houdt de server het tweede bestand tegen. Klik op "Combine the changes" om te zien wat erin staat. Met "Save into main" voeg je de twee samen. Alleen waar beiden dezelfde waarde hebben veranderd, moet jij de knoop doorhakken.

**Een import gaat voor.** Stel: je hebt een lijn in `main` gecorrigeerd, en dan komt de volgende levering binnen, zonder jouw correctie. Vanaf dat moment geldt de nieuwe data, en staat jouw correctie alleen nog in de geschiedenis. De server waarschuwt je niet. Maak je eigen wijzigingen dus niet op de plek waar de leveringen binnenkomen, maar houd deze volgorde aan:

1. Maak je wijzigingen in een eigen branch. Een [project](#plan-the-grid-of-the-future) is de beste keuze.
2. Importeer nieuwe data in de bovenliggende branch (parent), meestal `main`.
3. Klik in het project op "Update from main". Zo komen je wijzigingen boven op de nieuwe data te liggen. Hebben beide kanten dezelfde waarde veranderd, dan beslis jij.
4. Merge het project in de bovenliggende branch. Nu bevat de nieuwste data jouw wijzigingen.

Waarom een project en niet gewoon een branch? Voor een kleine correctie is een branch genoeg. Stamgegevens hebben geen tijdstip, dus je correctie geldt volgende week ook nog. Een project heeft meer te bieden: een datum, de knop "Update from main", en een waarschuwing als iemand anders ook plannen heeft met dezelfde objecten.

Nog geen data voor morgen? In een studie kun je aan het einde van de pagina "Models" de invoer van één tijdstip naar een nieuw scenariotijdstip kopiëren. De belastingen van vandaag zijn een goed begin voor morgen.

## Data vinden en begrijpen {#find-and-understand-data}

*Het probleem: één vermogensschakelaar staat in meerdere bestanden, en geen daarvan vertelt het hele verhaal.*

Er zijn drie wegen naar een object:

- **Search** (zoeken) op een naam, een type of een identificatie. Terwijl je typt, zie je de eerste suggesties: met "line" krijg je alle lijnsegmenten. Een sterretje staat voor willekeurige tekst, bijvoorbeeld `T1*`. Met de toets `/` begin je op elke pagina meteen te zoeken.
- **Data** begint met de meest gebruikte bedrijfsmiddelen en hun aantallen. Daarna volgt een lijst van alle types. Bij een algemeen type horen ook de speciale types: onder "Energy consumer" vind je ook de belastingen van het type ConformLoad. Kies een type om de objecten te zien. Met "Show as a table" krijg je precies de kolommen die je wilt.
- **Grid structure** (netstructuur), een weergave van "Data", leidt je van een regio naar de stations en spanningsniveaus.

Wat bij jou "T1" heet, heet bij je collega's van het kaartsysteem "4711". Onder "Import and export" kun je voor elk systeem een lijst met zulke namen laden. Dan vind je de transformator ook als je op 4711 zoekt, en op zijn pagina staan beide namen. Zo'n lijst vertelt je nog meer: een naam zonder object is een gat tussen de twee systemen.

Op de pagina van een object komen de [profielen](./profiles) weer samen. De eerste tabel, meestal "Core Equipment", komt uit het profiel waarin het object ontstaat, en de andere vullen die aan. Naast elke waarde staat een trefwoord zoals EQ of SSH. Bij namen met een stippellijn hoort een beschrijving uit het schema. Onderaan zie je welke objecten naar dit object verwijzen.

"Diagrams" toont dezelfde objecten als plaatje, als de data [DL of GL](./exchange#a-drawing-and-a-map) bevat. Met "Make a diagram" krijg je een nieuw schema uit de verbindingen in de data.

## Wijzigen en opslaan {#change-and-save}

*Het probleem: van een wijziging die nog niet af is, mogen de anderen geen last hebben.*

Open als `mona` een lijn en klik op "Edit". Je werkt nu in een eigen kopie. Verander de weerstand en klik op "Add to your changes". De oude waarde blijft naast de nieuwe staan. Een nieuwe waarde die sterk afwijkt, krijgt een markering, want een komma op de verkeerde plaats overkomt iedereen weleens. Je kunt zoveel objecten veranderen als je wilt. Voor veel dezelfde wijzigingen is "Show as a table" sneller, en voor honderden objecten [gebruik je een spreadsheet](#work-with-a-spreadsheet).

Bestaat iets nog niet? Tijdens het bewerken vind je op de pagina van een station de lijst "Add a part" (een onderdeel toevoegen). Kies wat je nodig hebt, bijvoorbeeld een spanningsniveau. Het nieuwe object is dan al aan zijn station gekoppeld.

Boven aan elke pagina staat nu "Your changes" (jouw wijzigingen), met het aantal erbij. Met een login vind je ze ook in een andere browser terug. Klik op "Your changes" als je klaar bent. Je ziet dan elk gewijzigd object. Je kunt de wijzigingen een voor een terugdraaien, of met "Discard …" alles weggooien. Tevreden? Schrijf een bericht en klik op "Save into main". Alle wijzigingen samen worden één commit.

Alleen een modelmanager kan `main` veranderen. De wijzigingen van `mona` gaan dus naar een nieuwe branch, en de pagina doet een voorstel voor de naam. Een [branch](./parallel-plans#do-it-every-day) is een reeks versies met een eigen naam, naast `main`.

Wat als iemand dezelfde waarde heeft veranderd voordat jij opsloeg? Dan slaat de server niets op en laat hij beide waarden zien. Jij kiest de juiste. Dit is de [drieweg-merge](./parallel-plans#put-the-changes-together), met een mens voor het moeilijke deel.

Ging er onderweg een stap mis? Zolang je niet hebt opgeslagen, staat elke stap op de pagina "History". Daar kun je de laatste stappen helemaal terugdraaien. Een opgeslagen commit blijft in de geschiedenis staan, omdat andere gebruikers er misschien al mee werken. Klik daarnaast op "Undo": de pagina laat eerst zien wat er dan verandert, en maakt daarna een nieuwe commit met de omgekeerde wijzigingen. Heeft een latere commit dezelfde waarde veranderd, dan beslis jij welke waarde de juiste is.

## Werken met een spreadsheet {#work-with-a-spreadsheet}

*Het probleem: er staan tweehonderd nieuwe belastingen in een lijst, en niemand wil tweehonderd formulieren invullen.*

Open een type onder "Data" en kies "Show as a table". De groep "CSV file" verbindt deze tabel met je spreadsheet:

1. Klik op "Export". Zijn er nog geen objecten van dit type? Neem dan "Empty file": daar staan alle kolommen in die het schema kent.
2. Verander het bestand in je spreadsheet.
3. Klik op "Edit" en daarna op "Import".

Wat je in het bestand schrijft, bepaalt wat er gebeurt:

| Je wilt | Schrijf |
|---|---|
| Een waarde veranderen | De nieuwe waarde in de cel |
| Een waarde verwijderen | Niets: maak de cel leeg |
| Een object toevoegen | Een nieuwe rij met een lege `Identifier` |
| Een object verwijderen | `delete` in de kolom `Action` |

Een rij die je uit het bestand haalt, wordt in het net niet verwijderd. Je kunt dus gerust alleen de tien rijen overhouden waar het je om gaat.

Een nieuwe belasting moet bij een spanningsniveau horen. In plaats van de identificatie mag je ook de naam van het niveau invullen, zolang er maar één niveau zo heet. De kolommen die met "Name of" beginnen, zijn er alleen voor het leesgemak. De import negeert ze.

Schrijft je spreadsheet `0,5` in plaats van `0.5`? Kies dan "Decimal comma" (decimale komma), zowel vóór de export als vóór de import. Een getal zoals `1.500` weigert de pagina dan. Is dat anderhalf of vijftienhonderd? Wie gokt, zit er de helft van de keren naast.

Voordat er iets verandert, krijg je een voorvertoning: hoeveel objecten nieuw, gewijzigd, verwijderd of gelijk gebleven zijn, en elke wijziging in een tabel. Is er ook maar één cel fout, dan wordt er niets geïmporteerd, en vertelt de pagina in welke rij en kolom je moet zoeken. Met "Add to your changes" komt alles in één stap in je eigen kopie.

Pas op met een bestand waar nieuwe rijen in staan. Importeer je het een tweede keer, dan krijg je alle nieuwe belastingen dubbel. De pagina waarschuwt je daarvoor. Wil je de nieuwe belastingen later nog veranderen, exporteer de tabel dan opnieuw: nu hebben ze identificaties.

## Valideren {#validate}

*Het probleem: een waarde kan het juiste type hebben en toch onzin zijn.*

Ga naar "Validation", kies een regelset en klik op "Validate the data". Een **regelset** (rule set) is een groep [SHACL-shapes](./validate-the-breakers) voor één taak. In het rapport staan de bevindingen gegroepeerd, en vanuit elke bevinding kun je doorklikken naar het object.

In de demo zitten een paar voorbeeldregels. Een daarvan zegt dat een grenswaarde voor korte tijd niet lager mag zijn dan de permanente. Je kent dit probleem uit [Getallen die liegen](./numbers#is-the-line-overloaded).

Op de pagina "Rules" voegt een modelbeheerder de shapes van ENTSO-E of andere shapes toe. Daar bepaal je ook wanneer een regelset aan de beurt is. Hij kan op de achtergrond draaien, of een actie tegenhouden als hij een fout vindt.

Een rapport zonder bevindingen betekent niet dat het net klopt. Het betekent dat [deze regels](./validity) niets hebben gevonden.

## Kwaliteitspoorten {#quality-gates}

*Het probleem: "Is het net goed genoeg?" Goed genoeg waarvoor?*

Een net zonder kortsluitdata is waardeloos voor een beveiligingsstudie, maar prima voor een loadflow. Met één antwoord voor alle doelen kom je er dus niet. Een **kwaliteitspoort** (quality gate) beantwoordt de vraag voor één doel. Het is een regelset met een kenmerk, bijvoorbeeld "Ready for power flow" (klaar voor de loadflow).

De demo heeft voor elk soort data een poort. "Structure of the grid" controleert hoe het net is opgebouwd, in de stamgegevens en in de projecten. "Ready for power flow" controleert de studie: heeft elke belasting een vermogen? Bij de stamgegevens van de demo heeft die vraag geen zin, want daar heeft geen enkele belasting er een. Waarvoor een poort geldt, staat in het veld "Applies to".

De pagina's "Start", "Validation", "Your changes", "Review" en de pagina van een commit tonen elke poort met een van deze antwoorden:

| Status | Betekenis |
|---|---|
| ✔ Passed (geslaagd) | De regels van deze poort vonden niets dat je tegenhoudt. De pagina vertelt ook hoeveel sets met shapes er zijn uitgevoerd, en hoeveel regels er uitstaan. |
| ✖ Not passed (niet geslaagd) | Een regel vond een probleem, een regel gaf een fout, of er ontbreekt data die nodig is. Dat kan ook een boundary zijn waar je EQ naar verwijst en die niemand heeft geïmporteerd. |
| ▲ Out of date (verouderd) | Er is een rapport, maar de data of de regels zijn daarna veranderd. |
| ○ Not examined (niet gecontroleerd) | Niemand heeft deze data gevalideerd, of er zijn geen regels voor. |
| … Running (bezig) | Wacht even. |
| – You cannot read all data of this gate (je kunt niet alle data van deze poort lezen) | Een deel van de data is voor jou verborgen. Niemand kan je dus beloven dat alles goed is. |

Met "Validate" controleer je de data voor alle poorten die geen actueel antwoord hebben. Bevat je dataset meer dan één net, dan krijgt elk net een eigen rij. En bij veel tijdstippen open je "All authorities and times" op de pagina "Validation" om ze allemaal te zien.

### Een poort maken {#make-a-gate}

Je hebt hiervoor het recht "Rules" nodig. Een modelbeheerder heeft het altijd, en kan het op de pagina "Permissions" ook aan jouw rol geven. Ga naar "Rules". Onder de regelsets staan twee concepten (drafts): één voor een loadflow en één voor een kortsluitberekening. Ze zijn allebei voor studies bedoeld, want ze hebben waarden voor een bepaald tijdstip nodig. Zo'n concept zoekt de shapes in je dataset uit op basis van hun profielen. Het weet niets van je werk en doet pas iets als je het opslaat. Bekijk het dus net zo kritisch als een voorstel van een nieuwe collega.

Een poort die je uit een concept maakt, wacht in het begin op jou: je krijgt pas een nieuw antwoord als iemand op "Validate" klikt. Wil je het antwoord na elke wijziging zien? Open dan de instellingen van de poort en zet "Each commit on a branch" op "in the background" (op de achtergrond). De server doet het werk dan terwijl jij verdergaat.

Zijn er in de dataset geen shapes voor de profielen die nodig zijn, dan vertelt de pagina je welke ontbreken. De demo, met maar een paar regels, is daar een voorbeeld van. Voeg dan eerst de shapes van ENTSO-E toe.

### Als een regel te streng is {#when-a-rule-is-too-strict}

Gepubliceerde regels zijn voor iedereen gemaakt. Soms houdt zo'n regel je tegen om iets wat er voor jou niet toe doet. Blijf dan van het bestand af, en geef de regel in jouw poort een **eigen ernstniveau** (severity):

- Voor één regel open je een rapport. Naast elke groep bevindingen staat een veld met het niveau. Kies een ander niveau, schrijf erbij waarom en sla op.
- Voor veel regels open je de regelset op de pagina "Rules". Filter de lijst, kies de regels en stel het niveau voor allemaal tegelijk in.

Bij "Warning" (waarschuwing) en "Info" blijven de bevindingen zichtbaar, maar ze houden niets tegen als de poort alleen op overtredingen let. "Off" (uit) gaat verder: de server kijkt er niet eens meer naar, en een probleem blijft dan onopgemerkt. Daarom vertelt de poort altijd hoeveel regels er uitstaan, en noemt het rapport ze bij naam.

Een reden is verplicht. Elk rapport toont die naast het gepubliceerde niveau, met jouw naam erbij. Want over twee jaar vraagt iemand zich af waarom deze regel niet meetelt. En misschien ben je dat zelf wel.

Heb je een strengere en een soepelere variant nodig? Met "Copy" maak je een tweede poort waarin elke regel hetzelfde niveau houdt.

## Een tweede persoon laten meekijken {#ask-a-second-person}

*Het probleem: over je eigen fouten lees je heen.*

Zodra `mona` in haar nieuwe branch heeft opgeslagen, komt ze op de pagina "Review" (beoordeling). Daar staan alle wijzigingen van de branch. De titel is al ingevuld, op basis van haar bericht. Ze klikt op "Ask for a review". Zo ontstaat een **wijzigingsset** (change set): een voorstel met een status en een geschiedenis van opmerkingen.

Nu is `max` aan de beurt. De wijzigingsset staat voor hem klaar op de pagina "Start". Hij leest de wijzigingen en heeft twee keuzes:

- "Approve and merge" (goedkeuren en mergen) brengt de wijzigingen naar `main`.
- "Reject" (afwijzen) stuurt ze terug. Daar hoort een opmerking met de reden bij.

Verandert `mona` ondertussen haar branch, dan meldt de pagina dat. Zo keurt niemand iets goed wat hij niet heeft gezien.

## Het net van de toekomst plannen {#plan-the-grid-of-the-future}

*Het probleem: een nieuw station is over drie jaar klaar. De data moet er nu al zijn, maar niet in het net van vandaag.*

Een **project** is een plan met een streefdatum en een eigen branch. Ga naar "Projects" en kijk naar de tijdlijn van de demo. De tabel vergelijkt elk project met de andere data. Let vooral op deze twee kolommen:

- "Parent": heeft iemand dezelfde data in `main` veranderd?
- "Other projects" (andere projecten): veranderen twee plannen dezelfde objecten? In de demo geven twee projecten het station Alfavik elk een andere naam. Open een van die projecten: daar staat wie er met elkaar om de tafel moeten, en hoe je het conflict kunt oplossen.

Klik op "New project" voor een eigen plan. Het krijgt een nieuwe branch, of je kiest een branch waar je wijzigingen al in zitten. Op de pagina van het project ga je met "Edit the grid" naar die branch, en daar bewerk je de data zoals altijd. Komt er in `main` een nieuwer model, gebruik dan "Update from main". Een modelmanager keurt het plan goed met "Agree" en merget het later, als het werkelijkheid wordt.

En hoe ziet het net er op een bepaalde dag uit? Klik in de balk bovenaan op "Today" en kies een latere datum. De datums van de projecten staan al in de lijst. De server neemt `main` en legt daar alle projecten tot die datum bovenop, ook als ze alleen nog gepland zijn. Met de gewone pagina's loop je dan door het net van de toekomst. Veranderen kun je het niet, en ook aan `main` verandert er niets. In de balk zie je hoeveel projecten erin zitten, welke niet pasten en waarom. Vertrouw je alleen op plannen die al zijn goedgekeurd? Klik dan op "Show only agreed projects".

Op de pagina "Projects" vind je dezelfde berekening onder "Future grid" (toekomstig net). Daar kun je het resultaat ook meteen valideren.

De server wist dit net na enige tijd. Heb je het weer nodig, laat het dan gewoon opnieuw berekenen.

## Het net aan tijdreeksen koppelen {#connect-the-grid-with-time-series}

*Het probleem: in de prognose heet een generator `PLAN.NORTH.P`, in het net heet hij G1, en er is maar één collega die weet dat die twee namen bij elkaar horen.*

Plannen, prognoses en metingen staan meestal in een andere database. Daar hebben de reeksen hun eigen namen. In een **mapping** leg je vast welke reeks bij welke waarde in het net hoort. In cimnemom is dat gewone data, met het trefwoord `TSM`. Je kunt een mapping dus bewerken, laten beoordelen en de geschiedenis ervan bekijken, net als bij een lijn of een belasting.

Een modelbeheerder hoeft dit maar één keer klaar te zetten. Op de pagina "Datasets" staat onder "Profiles from cimnemom" een rij voor `TSM`. Met één knop voeg je het profiel en de bijbehorende regels toe. Daarna staat de pagina "Time series" (tijdreeksen) in het menu.

Een mapping bestaat uit drie soorten objecten:

| Object | Wat het vertelt | Voorbeeld |
|---|---|---|
| Provider (leverancier) | Welk systeem de reeks heeft | `PLANS`, in de groep `forecast` |
| Series (reeks) | De exacte naam in dat systeem | `PLAN.NORTH.P` |
| Target (doel) | Welke eigenschap van welk object de waarde krijgt | Het werkzame vermogen van G1 |

Een doel kan ook maar een deel van een reeks krijgen. Bij één plan voor een centrale met twee gelijke machines krijgt elke machine het aandeel 0,5. Met de factor verander je de eenheid of het teken. Een plan met positieve getallen voor productie heeft de factor −1 nodig, want in CIM is [productie negatief](./numbers#the-sign-is-a-direction).

De pagina "Time series" stelt daarna de juiste vragen. Wat klopt er niet? Een reeks met de aandelen 0,5 en 0,4 verliest een tiende van haar vermogen. Wat ontbreekt er? Voor elk type zie je hoeveel objecten een reeks hebben, en in een studie ook voor hoeveel vermogen er nog geen reeks is. Klik op een rij en het grootste gat staat bovenaan. Met "Connect" maak je er een nieuw doel voor.

Het kan ook anders: in het formulier van een belasting of een machine zit het onderdeel "Values from series" (waarden uit reeksen). Zo komen een nieuwe machine en haar plan samen in het net, in één commit.

Een object zonder reeks is niet altijd een fout. Maar bij een machine van 500 MW waar niemand een plan voor heeft, mag je best even navragen.

::: info Nog niet compleet
cimnemom leest de waarden nog niet uit de andere database. Voorlopig is de mapping dus documentatie, maar wel documentatie die een computer kan controleren.
:::

## Iets proberen zonder risico {#try-something-without-a-risk}

*Het probleem: voor een "wat als"-vraag moet je veel wijzigen, en niemand wil die wijzigingen bewaren.*

Een **studie** (study) is een aparte kopie van het net voor een periode. Het is een dataset op zich. Kies de stamgegevens, ga naar "Studies" en klik op "New study …". Je krijgt twee vragen:

- **Welk net?** Dat van vandaag, dat van een project, of dat op een latere datum.
- **Welke data per tijdstip** ("Data with times")? Die haal je uit bestanden, uit een levering of uit een andere studie. Kies in de demo "From a different study" en dan `demo-study`. Zonder die data weet niemand hoeveel de belastingen verbruiken. Staan er typische belastingen in je stamgegevens? Dan vallen die in voor elk tijdstip waarvoor de studie zelf niets heeft, en zie je dat op de pagina's aan een ▲.

De periode en de naam stelt de pagina zelf voor. Kijk ze even na en klik op "Make the study". Onder "Only a part of the data" kun je de studie beperken tot enkele modelverantwoordelijken (authorities), of profielen weglaten.

Op de startpagina van de studie zie je daarna wat er voor een berekening nog ontbreekt. Staat er "Ready for a calculation", dan heb je alles. Zo niet, dan noemt een lijst de ontbrekende bestanden en de objecten zonder waarden, en kun je vanuit de lijst direct naar de plek waar je ze aanvult.

Verander wat je wilt. De bron merkt niets van je studie, en de studie merkt niets van nieuwe data in de bron. "Compare" (vergelijken) toont wat je sinds het begin hebt veranderd, of wat er anders is in een tweede studie. Op de pagina "Compare" vind je dat onder "Studies".

Verwijder je een object in een studie, dan verdwijnen zijn waarden ook op alle andere tijdstippen, bijvoorbeeld zijn vermogen in elk uur. Voordat je op "Delete" klikt, zie je om hoeveel waarden en tijdstippen het gaat. Eén keer "Undo" haalt alles terug. De resultaten van berekeningen blijven staan, ook die op het gekozen tijdstip, maar de server weet dat ze verouderd zijn. Reken opnieuw om nieuwe te krijgen.

Wat gebruik je dus wanneer?

| Je wilt | Gebruik |
|---|---|
| Het net van vandaag corrigeren of veranderen | Een branch en een beoordeling |
| Een wijziging voor een latere datum voorbereiden | Een project |
| Andere aannames proberen voor een dag of een week | Een studie |
| Een loadflow berekenen | Een studie, ook voor een project |

## Zien welke versies bij elkaar horen {#see-which-versions-belong-together}

*Het probleem: "neem van elk profiel het nieuwste bestand" [geeft een onjuist beeld](./model-header#the-result-that-is-too-old).*

Bij stamgegevens is dat eenvoudig: van elk model is er één actuele versie. Maar een studie kan veel netten, uren en versies bevatten. De **context** is het deel dat nu voor jou geldt. De balk boven elke pagina met data toont de modelverantwoordelijken en het scenariotijdstip, en je kunt ze daar veranderen. Zit het huidige uur in de studie, dan begint de pagina daar; in de lijst heet dat "Now". Anders ga je verder bij het tijdstip dat je het laatst hebt bekeken. Het tijdstip staat altijd in het adres, dus een link die je vandaag verstuurt, laat morgen nog dezelfde data zien. De server doet dan dit:

1. Hij neemt de nieuwste invoer voor dit tijdstip, bijvoorbeeld EQ en SSH.
2. Hij volgt de verwijzingen daarvan naar de andere modellen die nodig zijn, zoals de boundary.
3. Hij voegt een resultaat toe, zoals TP of SV, maar alleen als het uit precies deze invoer is gemaakt.

Voor de boundary geldt [een eigen regel](./assembly#the-boundary-is-an-exception). De server neemt de versie die op het scenariotijdstip geldig is, ook als er in een header nog een oudere staat. Op de pagina "Context" zie je dan een opmerking. Pas als een net een object gebruikt dat niet meer in deze versie zit, is er een probleem.

Verander je een belasting, dan verdwijnt de oude SV uit de context. Dat is geen fout. Het is een spanning voor een [toestand die niemand meer aanneemt](./power-flow#a-result-has-an-expiry-date). De pagina waarschuwt je dan: "The data is not complete." (de data is niet compleet). De link "Show the reasons" opent de pagina "Context". Die toont de gekozen modellen, de modellen die zijn weggelaten, de modellen die ontbreken, en waarom.

Wil je het oude resultaat met zijn oude invoer zien? Klik daar op "Start from the newest SV". De server begint dan bij het resultaat en neemt precies de versies die daarvoor zijn gebruikt.

## Een loadflow berekenen {#calculate-a-power-flow}

*Het probleem: de data is veranderd, en het resultaat past er niet meer bij.*

Een loadflow bereken je altijd in een studie. Kies in de demo dus bovenaan de dataset `demo-study`. Zit je nog in de stamgegevens, dan stelt de pagina "Calculations" voor om een studie te maken.

Ga naar "Calculations". Kies één net en een tijdstip en bekijk de parameters. Staat er al een resultaat op de pagina? Dan open je het formulier met "New calculation". De gebruikelijke waarden zijn een goed begin. Klik dan op "Calculate". De berekening draait in een apart programma, een **module**. Bij cimnemom zit een module voor PowSyBl, een opensourcebibliotheek voor netberekeningen. De beheerder van de server kan een tweede module toevoegen, voor [Sparlectra](https://github.com/Welthulk/Sparlectra.jl). Dan kun je hetzelfde net met allebei doorrekenen en de resultaten vergelijken.

Is de berekening [geconvergeerd](./power-flow#did-it-converge), dan lees je: "The power flow has a solution." (de loadflow heeft een oplossing). De grote getallen daaronder beantwoorden de volgende vraag: is het net veilig? De tabel "Violated limits" (overschreden grenswaarden) noemt dan elke overbelaste lijn, en elke spanning die buiten haar grenzen valt.

Klik in een rij op "Show" en je ziet het object op een schema, met kleuren voor de belastingsgraad. Zit er in je data geen schema van dit station? Dan tekent de pagina er zelf een op basis van de verbindingen.

In het begin is het resultaat alleen voor jou zichtbaar.

- "Open" toont het op alle gebruikelijke pagina's.
- "Adopt into …" (overnemen in) brengt het naar je wijzigingen, je branch of een nieuwe branch.
- "Discard" gooit het weg.

De duur, de parameters en andere getallen staan onder "Details".

Voor de [uitval van afzonderlijke elementen](./power-flow#what-if-a-line-fails) kies je "Outages (N-1)" als berekening. Je krijgt een lijst met de ernstigste uitvalsituaties bovenaan. Aan de data verandert er niets. Terwijl de module rekent, zie je aan een balk hoeveel uitvalsituaties al zijn doorgerekend.

Is er geen oplossing, dan toont de pagina de reden. Bij data met veel scenariotijdstippen kun je er in één berekening een paar of allemaal meenemen. Mislukt er een, dan gaat de berekening voor de andere gewoon door.

Na een loadflow voor veel tijdstippen wil je ook weten hoe lang een probleem duurt. De lijn in de grafiek toont de hoogste belastingsgraad op elk tijdstip. Daaronder heeft elk object met een overschreden grenswaarde een of meer balken, van het begin tot het einde van het probleem, met de slechtste waarde erbij. De tabel met de tijdstippen begint niet om middernacht, maar met het slechtste moment. Klik op de lijn, of beweeg met de pijltoetsen, en open het net op dat tijdstip.

Let wel op: bij meer dan 50 problemen op één tijdstip staan alleen de grootste in de lijst. De pagina meldt dan dat de balken niet compleet zijn.

En wat zit er *dicht bij* zijn grens? Een object zonder balk kan best op 99% zitten. Onder de balken staat daarom een tabel met een rij per object en een kolom per uur. Bovenaan staan de overschreden grenswaarden. Met "near the limit" zie je wat daar vlak onder zit. Elk uur toont zijn slechtste waarde, dus een korte piek valt niet weg. Klik op het uur en je ziet alle kwartieren. Het tekeningetje naast de grootste problemen laat zien waar ze zitten: vijf problemen rond één station hebben vaak één oorzaak.

Je hoeft hier niet zelf voor te rekenen: de pagina "Results" toont hetzelfde op basis van de data, ook als de resultaten uit een bestand van iemand anders komen.

De pagina vertelt je ook voor welke tijdstippen er geen resultaat is, of alleen een oud. In de tabel zijn die vakjes gearceerd. Want "geen overschreden grenswaarde" is iets heel anders dan "geen resultaat". Om dezelfde reden telt de pagina de objecten die ze niet kon vergelijken, bijvoorbeeld een lijn zonder vermogensstroom in het bestand.

Een hele dag doorrekenen kost wat tijd, maar je hoeft er niet bij te blijven zitten. Op het tabblad "Your calculations" staat alles wat je hebt gestart, in alle datasets: wat nog moet beginnen, wat loopt, wat mislukt is en waarom. Je kunt een berekening daar ook stoppen, bijvoorbeeld omdat je de verkeerde dag had gekozen.

### Zou een tweede transformator helpen? {#would-a-second-transformer-help}

In `demo-study` staat in de tabel "Violated limits" de transformator CT31_T401 van Svedala, met meer dan 100% van zijn grenswaarde. Open hem, klik op "Copy" en vul een naam in. De pagina laat zien wat er allemaal bij hoort: twee terminals, twee zijden, twee sets grenswaarden. Die krijgen allemaal nieuwe identificaties, en de kopie heeft dezelfde verbindingen. Meer is er in de data niet nodig om twee transformatoren parallel te schakelen. Reken opnieuw en de overbelasting is weg.

Dat was een snelle proef, en die blijft in de studie. Voor een echt plan moet de transformator in de stamgegevens staan. In de demo heeft iemand dat al gedaan: ga naar `demo` en open het project "Second transformer in Stenforsen". Klik op "Make a study …", neem de belastingen en de opwekking over uit `demo-study` en laat de loadflow berekenen. De hoogste belastingsgraad daalt van ongeveer 127% naar 89%, en er wordt geen grenswaarde meer overschreden.

De studie meldt ook dat een paar objecten nog geen waarden hebben. Dat klopt: voor een transformator die nog niet bestaat, heeft niemand meetwaarden. De berekening vindt toch een oplossing. Maar vul de waarden wel aan voordat je de transformator bestelt.

### Waar is er nog ruimte voor een zonnepark? {#where-is-space-for-a-solar-park}

Iemand wil 20 MW aansluiten. Waar kan het net dat aan? Kies "Capacity for connections" (capaciteit voor aansluitingen) als berekening en "GENERATION" (productie) als nieuwe aansluiting. De module probeert elk spanningsniveau en voegt steeds meer vermogen toe, tot de eerste lijn, transformator of spanning buiten de grenzen komt. In de tabel zie je hoeveel megawatt er nog bij kan, en waar het op vastloopt.

Meestal is dat een lijn, een transformator of een spanning. "Also without the connection" (ook zonder de aansluiting) betekent dat de grenswaarde vandaag al wordt overschreden, en dat jouw park het nog erger maakt. Er kunnen ook andere redenen zijn:

- **De generatoren hebben geen reserve meer.** Iemand moet het vermogen voor een nieuwe belasting leveren. Zitten alle generatoren op hun maximum, dan ligt het niet aan de plaats zelf.
- **Geen oplossing met meer vermogen.** Met meer vermogen vindt de berekening geen toestand van het net meer. Kijk naar de spanningen in de buurt van deze plaats.
- **Het grootste onderzochte vermogen.** De zoektocht eindigde bij de waarde die je hebt ingevuld. De plaats kan dit vermogen aan, en mogelijk meer.

Staan er in de data geen grenswaarden, dan komt er altijd het grootste onderzochte vermogen uit. Dat is geen goed nieuws: er ontbreekt gewoon data. De getallen zijn ook niet tot op de laatste megawatt nauwkeurig: de zoektocht stopt zodra ze er minder dan 2% naast zit.

Wees dus voorzichtig met de getallen. Elk getal geldt alleen als niemand anders iets aansluit: twee parken die elk op zichzelf passen, passen samen misschien niet. De berekening gaat er ook van uit dat alle elementen in bedrijf zijn. Met één [uitgevallen lijn](./power-flow#what-if-a-line-fails) is er minder ruimte.

### Wat is er veranderd sinds het vorige uur? {#what-changed-since-the-last-hour}

De berekening van gisteren had een oplossing, die van vandaag niet. Ga naar "Compare" en kies de twee tijdstippen onder "Versions and times". De eerste tabel noemt elke eigenschap die verschilt: het werkzame vermogen van 73 belastingen, bijvoorbeeld, met een som van +2.084 MW. Klik op die rij en de grootste wijzigingen staan bovenaan. Meestal heb je de oorzaak dan al gevonden.

Op dezelfde pagina vergelijk je twee versies, of de resultaten van twee berekeningen. Verander één parameter, reken opnieuw en klik op "Compare".

### Waar de getallen vandaan komen {#where-the-numbers-come-from}

In de geschiedenis staat met welke module en welke versie je hebt gerekend, welke parameters je hebt veranderd, en welke versie van de invoer erbij hoort. Zo kun je volgend jaar nog uitleggen hoe je aan de getallen komt.

## Het routinewerk aan een workflow overlaten {#let-a-workflow-do-the-routine}

*Het probleem: kopiëren, valideren, berekenen. Elke ochtend dezelfde drie stappen, en altijd vergeet je er wel een.*

Een **workflow** is een reeks stappen die de server voor je uitvoert. Je start hem en doet de browser dicht. De server werkt gewoon door, ook na een herstart. Je vindt de workflows op de pagina "Workflows".

Er zijn twee soorten workflows, omdat er ook twee soorten data zijn:

| Data | Wat de workflows ermee kunnen |
|---|---|
| Stamgegevens (master data): het net, los van een bepaalde dag | Ze valideren, op `main` of op de branch van een project |
| Een studie: een kopie voor een periode | De kopie maken en valideren, en loadflows, uitvalsituaties of vrije capaciteit berekenen |

Je ziet alleen de workflows die bij je dataset passen. Zo kan niemand per ongeluk een loadflow met stamgegevens berekenen. Daar zitten namelijk geen belastingen in die bij een tijdstip horen.

Elke dataset heeft al één workflow voor studies: "Basic steps for a study" (de basisstappen voor een studie). Die kopieert de stamgegevens en valideert ze. Daarna stelt hij twee kleine programma's een vraag. Het eerste vertelt welke versie van CGMES er in de studie zit. Het tweede vertelt of er voor elk tijdstip al berekende spanningen zijn. Alleen als er een resultaat ontbreekt, berekent de workflow de loadflow.

In de demo mag een workflow pas iets doen als een beheerder dat goedvindt. Open dus als `ada` de pagina van deze workflow, voeg het ontbrekende recht toe en keur de definitie goed.

Meld je nu aan als `mona` en maak een studie van `demo`, met de belastingen en de opwekking uit `demo-study`. In het veld "After the copy" (na de kopie) is de workflow al gekozen. Geef aan wie de modelverantwoordelijke van het resultaat is en klik op "Make the study". Je komt op de pagina van de **run**: één uitvoering van de workflow. Bij elke stap zie je wat hij doet, hoe lang hij duurt en wat hij heeft gevonden, met een link naar zijn commit, zijn rapporten of zijn berekening. Tot de run klaar is, herinnert elke pagina van de studie je eraan dat de data nog kan veranderen.

De nieuwe studie heeft wel de belastingen van de andere overgenomen, maar niet de resultaten. Die horen bij een andere kopie van het net, en dus berekent de workflow de loadflow. Start dezelfde workflow nu nog eens in de nieuwe studie, op de pagina "Workflows". Deze keer staat er bij de loadflow "not necessary" (niet nodig), met de reden erbij: er is voor elk tijdstip een resultaat. Verander een belasting en start hem een derde keer, en de server rekent weer. Het oude resultaat telt dan niet meer mee.

Een run kan ook **geslaagd zijn, met opmerkingen** (successful, with remarks). Dan is er iets gebeurd wat je even moet lezen, bijvoorbeeld een fout in de data die de andere stappen niet heeft tegengehouden.

### Je eigen stappen {#your-own-steps}

Als `ada` kun je meer workflows toevoegen. Met "Example for master data" en "Example for studies" sla je twee kleine JSON-bestanden op, die je naar wens aanpast. Met "Add files" (definities toevoegen) zet je ze daarna in de dataset. Dat kan ook met "Basic steps for a study": haal de validatie eruit, of laat Sparlectra rekenen in plaats van PowSyBl. Voor dat laatste verander je maar één woord in het bestand. De [handleiding](https://github.com/arne-bdt/cimnemom/blob/main/backup/docs/module-tutorial.md#exchange-or-delete-a-step) (in het Engels) laat beide zien. Klopt er iets niet, dan wordt er niets opgeslagen, en staat elk probleem in een tabel, met de stap erbij.

Een stap kan ook een programma van jezelf iets vragen. De twee meegeleverde programma's zijn elk zo'n honderd regels lang, en een nieuw programma bestaat vooral uit één SPARQL-query. In de [handleiding](https://github.com/arne-bdt/cimnemom/blob/main/backup/docs/module-tutorial.md) bouw je er stap voor stap een.

### Als een run mislukt {#when-a-run-fails}

Een run stopt bij de eerste stap die mislukt en vertelt je waarom. Meestal ligt het aan de data. Met een negatieve weerstand in een lijn is een loadflow niet veel waard.

Corrigeer de data en klik op "Continue" (doorgaan). De stappen die klaar waren, blijven klaar, en de andere gebruiken je gecorrigeerde data. Wil je een stap herhalen die gelukt was? "Do again" start hem, samen met alles wat erna komt. Voordat er iets start, zie je de lijst van deze stappen.

Bij "Continue" blijft staan wat je aan het begin hebt ingevuld. Had je de verkeerde modelverantwoordelijke gekozen, klik dan op "Start a new run with different inputs". Je oude waarden staan nog in het formulier, en de studie blijft dezelfde.

"Runs" toont de runs van alle datasets die je kunt zien. Je eigen runs kun je daar annuleren. De data van de stappen die klaar zijn, blijft bewaard.

## Het resultaat naar iemand sturen {#send-it-to-somebody}

*Het probleem: de ontvanger moet precies weten wat je hebt gestuurd.*

Ga naar "Import and export" en kijk naar "Export". Kies de modelverantwoordelijken, in een studie ook het tijdstip, en klik op "Export". Je krijgt een archief met CIMXML-bestanden voor alle modellen van de context. Bij data met veel scenariotijdstippen kun je ook een hele dag kiezen: dan zitten alle uren in één archief.

Sommige data is alleen voor je eigen collega's, bijvoorbeeld de namen van interne systemen. De beheerder van de server kan zulke profielen als intern markeren. Een export laat ze dan weg, en de pagina noemt ze. Mag de ontvanger deze data wel hebben? Kies die profielen dan voor dit bestand. Bij de volgende export blijven ze weer weg.

Voor alle uren van een studie ga je naar "Studies" en klik je op "Export …". Daar kies je tussen klein en veilig. Met volledige modellen is het bestand het grootst, maar elk uur is bruikbaar zonder de andere. Meestal is het bestand het kleinst als elk uur alleen het verschil met het uur ervoor bevat. Maar raakt er dan één uur zoek, dan heb je niets meer aan alle uren daarna. Verschillen met het eerste uur zitten ertussenin: alleen het eerste uur van elke modelverantwoordelijke mag niet verloren gaan.

Pas bij een export krijgt een gewijzigd model een nieuwe identificatie en een nieuw versienummer. Je twintig kleine commits daarvoor gaan niemand iets aan. Is er niets veranderd, dan krijg je dezelfde modellen opnieuw, met dezelfde identificaties.

Met "Only differences" (alleen de verschillen met een eerdere versie) krijg je [verschilmodellen](./differences). Stuur je data naar meer dan één plaats? Vul dan bij elke export de naam van de ontvanger in. De server onthoudt wie wat heeft, en zet in elk bestand precies wat deze ontvanger nog mist. En als er onderweg een bestand verloren gaat? Kies dan de laatste export die wel is aangekomen. Met één bestand is de ontvanger weer helemaal bij, en alles wat je daarna stuurt, past weer. Is de data bedoeld voor een andere RDF-database, kies dan JSON-LD of Jelly als formaat.

## De demo stoppen {#stop-the-demo}

```sh
docker compose -f backup/compose.demo.yaml down
```

Je wijzigingen blijven bewaard voor de volgende start. Met de optie `--volumes` wist het commando ze ook.

*Bron: de [documentatie van cimnemom](https://github.com/arne-bdt/cimnemom/tree/main/backup/docs). De ideeën over versies, wijzigingssets en projecten staan ook in de ENTSO-E CIM-based Network Model Management Implementation Guide, versie 1.0.*
