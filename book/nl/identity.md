---
original: "2ddf4f6dc837"
---

# Wie ben jij? Identiteit in CIM

In het ene bestand staat een vermogensschakelaar met zijn naam, in het andere met zijn schakelstand. Hoe weet een computer dat het twee keer om dezelfde vermogensschakelaar gaat?

Niet aan de naam. Kijk maar eens hoe vaak elke naam voorkomt:

<cim-example src="same-name.rq"></cim-example>

1.185 objecten hebben de naam "Terminal". Dat mag gewoon. Voor CGMES is een naam tekst voor mensen, en die hoeft niet uniek te zijn. Zelfs een goede naam kan je op het verkeerde been zetten. Wie is CL13?

<cim-example src="who-is-cl13.rq"></cim-example>

Eén lijn, plus de twee sets grenswaarden aan haar uiteinden.

## De mRID {#the-mrid}

De betrouwbare identificatie is de mRID, de master resource identifier. Dat is een UUID: een willekeurig getal, en zo lang dat niemand anders er ooit op uitkomt. Zo ziet dat eruit:

```
090b0ce5-64cc-4cd5-a0b6-e81bb3ba6ba5
```

In CIMXML, het uitwisselformaat van IEC 61970-552, wordt de mRID de RDF-identificatie van het object. Daar bestaan twee schrijfwijzen voor. De eerste staat in het bestand met de bedrijfsmiddelen en zegt "hier is een nieuw object". De tweede staat in het bestand met de toestand en geeft meer feiten over een object dat je al kent:

```xml
<!-- Equipment file: here is a new object. -->
<cim:Breaker rdf:ID="_7b87dfc6-4aa5-474d-939c-f6769c447758">

<!-- State file: more facts about an object that you know. -->
<cim:Breaker rdf:about="#_7b87dfc6-4aa5-474d-939c-f6769c447758">
```

`rdf:ID` introduceert een object. `rdf:about` voegt iets toe aan een object uit een ander bestand. De `#` is geen vergissing: `rdf:ID="_7b…"` en `rdf:about="#_7b…"` betekenen hetzelfde, *als beide bestanden hetzelfde basisadres hebben*. De underscore staat er omdat een XML-identificatie niet met een cijfer mag beginnen.

Een tool die CIMXML kent, maakt van beide schrijfwijzen `urn:uuid:7b87dfc6-…`. Dat is de vorm die je in dit boek ziet. In bestanden voor CGMES 2.4.15 kun je ook identificaties vinden die geen UUID zijn. Dan moet een tool een ander adres maken.

## De valkuil {#the-trap}

CIMXML-bestanden geven geen basisadres op (`xml:base`). Een algemene RDF-tool pakt dan maar wat er voorhanden is: de locatie van het bestand. Zo ziet Hammarvattnet eruit als je het met zo'n tool laadt:

<cim-example src="same-breaker-twice.rq"></cim-example>

Geen enkele vermogensschakelaar heeft een stand. Een foutmelding is er ook niet. De data is volledig, maar elke vermogensschakelaar bestaat twee keer: één keer als `file:///models/Svedala_EQ.xml#_7b87…` en één keer als `file:///models/Svedala_SSH.xml#_7b87…`. Voor RDF zijn twee verschillende IRI's twee verschillende dingen, tot iemand het tegendeel zegt.

Het deel na `#_` is nog wel hetzelfde, dus we kunnen de koppeling redden:

<cim-example src="compare-identifiers.rq"></cim-example>

Dit is een noodverband, geen genezing. Bij grote modellen is het traag, en je hebt het in elke query weer nodig. De echte remedie: geef de parser voor alle bestanden van een model hetzelfde vaste basisadres.

::: tip Probeer het zelf
Verander in het voorbeeld met de lege standen `SELECT ?name ?open` in `SELECT ?breaker ?open`. Nu zie je het volledige adres. Had je het probleem zonder dat adres gevonden?
:::

## Twee keer opgeschreven, en toch niet gelijk {#written-twice-and-different}

Het model herhaalt de identificatie als waarde, `cim:IdentifiedObject.mRID`. Elk object noemt zijn nummer dus twee keer. Komen die twee altijd overeen? Laten we het aan alle grafen vragen:

<cim-example src="mrid-differs.rq"></cim-example>

Bij één object niet. Het gaat om een grenspunt, en het is een klein foutje in de gepubliceerde testdata. Het model werkt toch, want alle verwijzingen gebruiken de identificatie van het object en niet de waarde. Een programma dat op de waarde koppelt, komt wel in de problemen.

## Drie gewoonten {#three-habits}

- Koppel op identificatie. Laat mensen de naam zien, maar koppel er nooit op.
- Geeft een koppeling niets terug? Bekijk dan eerst de ruwe IRI's van beide kanten.
- Maak niet bij elke export een nieuwe mRID. Voor iedereen die het bestand ontvangt, betekent een nieuwe identificatie een nieuw object.

*Bron: ENTSO-E RDF-Syntax User Guide, versie 2.0.0, over `rdf:ID`, `rdf:about` en `xml:base`.*

Volgende: [Klassen en overerving](./classes)
