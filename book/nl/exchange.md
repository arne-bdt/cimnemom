---
original: "eee661b24a7f"
---

# Van één net naar het geheel

Je weet wat er in een model zit. Nu sturen we het naar iemand.

Een vermogensschakelaar uit 1998 gaat tientallen jaren mee. Zijn stand verandert op een doodgewone dinsdag. En de spanning ernaast is elke seconde anders. Niemand wil dat telkens allemaal in één bestand versturen. Daarom knipt CGMES een model op in **profielen**. Een profiel is een afgesproken selectie van klassen en eigenschappen voor één doel.

| Korte naam | Profiel | Geeft antwoord op |
|---|---|---|
| EQ | Core Equipment (bedrijfsmiddelen) | Wat hebben we gebouwd, en hoe is het verbonden? |
| SSH | Steady State Hypothesis (stationaire aannames) | Wat nemen we aan voor dit moment? Schakelstanden, belastingen, productie. |
| TP | Topology (topologie) | Welke delen zijn elektrisch gezien één punt? |
| SV | State Variables (toestandsvariabelen) | Wat kwam er uit de berekening? Spanningen en vermogensstromen. |

Waar twee netten elkaar raken, beschrijft een klein extra model de gemeenschappelijke punten. Dat is de [boundary](./boundaries), het grensmodel. Oudere bestanden gebruiken er een speciaal profiel voor, Equipment Boundary (EQBD). Nieuwe bestanden gebruiken EQ.

Er zijn nog meer profielen: Short Circuit (SC, kortsluiting), Operation (OP, bedrijfsvoering), Dynamics (DY, dynamica) en [twee voor plaatjes](#a-drawing-and-a-map), Diagram Layout (DL, diagramindeling) en Geographical Location (GL, geografische ligging).

De bedrijfsmiddelen blijven lang hetzelfde. Voor het volgende uur stuur je alleen een nieuwe SSH, TP en SV.

<ProfileSheets />

## Een tekening en een kaart {#a-drawing-and-a-map}

EQ weet dat een vermogensschakelaar aan een rail zit. Het weet niet waar je hem moet tekenen. Twee profielen voegen dat toe:

- **DL** is voor tekeningen. Een `cim:Diagram` bevat diagramobjecten. Elk daarvan kan naar een object van het net verwijzen, en zijn punten hebben een x en een y op de tekening. Eén vermogensschakelaar kan op veel tekeningen staan, telkens op een andere plaats.
- **GL** is voor kaarten. Een `cim:Location` hoort bij een object van het net, en zijn punten zijn coördinaten in de echte wereld. Een station heeft genoeg aan één punt, maar bij een lijn kan het een hele rij zijn. De locatie vermeldt ook in welk coördinatenstelsel de punten staan.

Bij DL telt dus of de tekening prettig leest, en bij GL waar iets in het echt staat. Een loadflow heeft geen van beide nodig, want de lengte van een lijn is een waarde in EQ. De bestanden zijn optioneel, en je kunt ze apart uitwisselen. Wees voorzichtig met GL: de exacte ligging van een echt net is vaak vertrouwelijk.

De voorbeelddata van dit boek bevat geen DL en geen GL. De tekeningen op deze pagina's horen bij het boek en niet bij de data.

## Een etiket op elk bestand {#a-label-on-each-file}

Een bestand moet zeggen wat het is. Zijn **header** noemt het profiel, het moment dat het beschrijft, en de andere bestanden die het nodig heeft. Dit zijn de headers van Svedala:

<cim-example src="svedala-headers.rq"></cim-example>

Je ziet twee datums, en die betekenen niet hetzelfde. Het model beschrijft een nacht in juni 2022. De bestanden zijn geschreven in februari 2025. De pagina over de [modelheader](./model-header) laat zien wat hier mis kan gaan.

## Van individueel naar gemeenschappelijk {#from-individual-to-common}

Elke netbeheerder stuurt een **individueel netwerkmodel** (individual grid model, IGM): zijn eigen net, met alleen een eenvoudige vervanger voor de buren. Een coördinatiecentrum voegt ze allemaal samen tot het **gemeenschappelijke netwerkmodel** (common grid model, CGM). Voor de modellen van de volgende dag gaat dat in een vast ritme:

1. Elke netbeheerder maakt zijn prognose. Die bestaat uit één toestand voor elk uur, en al die toestanden delen één bestand met bedrijfsmiddelen.
2. Het coördinatiecentrum verzamelt de modellen en controleert ze.
3. Het verbindt ze aan de grenzen. De [boundary](./boundaries) zegt waar die punten liggen.
4. Het past de uitwisselingen tussen de netten aan, zodat ze op elkaar aansluiten.
5. Het berekent de vermogensstromen in het hele net.
6. Het stuurt het resultaat terug: een bijgewerkte toestand voor elke netbeheerder, en één gemeenschappelijke set spanningen en vermogensstromen.

Dan begint het echte werk: wat gebeurt er als deze lijn uitvalt?

In Svedala vind je alles voor dit verhaal: een buur, Belgovia, een boundary tussen die twee, en een coördinatiecentrum dat Jotunheim heet. In het deel [Modellen uitwisselen](./boundaries) lopen we al deze stappen met een model door.

## Wat je moet onthouden {#what-you-need-to-remember}

- CIM levert de woorden, en CGMES zegt hoe je ze voor een uitwisseling gebruikt.
- Dingen zijn objecten met een klasse, attributen en associaties.
- Terminals en knooppunten zeggen wat waarmee verbonden is.
- Een model is verdeeld in profielen, en elk bestand heeft een header.

Dat is genoeg om echte vragen te stellen.

*Bronnen: IEC 61970-600-1 en 600-2, met de vocabulaires van CGMES 3.0 voor DL en GL. ENTSO-E CGM Building Process Implementation Guide, versie 2.0.*

Volgende: [Alles is een triple](./what-is-rdf)
