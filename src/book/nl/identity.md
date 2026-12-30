---
original: "96ab5117a624"
---

# Wie ben jij? Identiteit in CIM

Een vermogensschakelaar staat in één bestand met zijn naam. Hij staat in een tweede bestand met zijn schakelstand. Hoe weet een computer dat beide bestanden dezelfde vermogensschakelaar bedoelen?

Niet door de naam. Probeer het: hoe vaak komt elke naam voor?

<cim-example src="same-name.rq"></cim-example>

1.185 objecten hebben de naam "Terminal". Dat mag gewoon. CGMES beschrijft een naam als tekst voor mensen, die mogelijk niet uniek is. Zelfs een goede naam kan je misleiden. Wie is CL13?

<cim-example src="who-is-cl13.rq"></cim-example>

Eén lijn, en de twee sets grenswaarden aan haar uiteinden.

## De mRID {#the-mrid}

De betrouwbare identificatie is de mRID, de master resource identifier. Dat is een UUID: een lang willekeurig getal dat niemand anders ooit zal trekken. Zo ziet dat eruit:

```
090b0ce5-64cc-4cd5-a0b6-e81bb3ba6ba5
```

In CIMXML, het uitwisselformaat van IEC 61970-552, wordt de mRID de RDF-identificatie van het object. Er zijn twee schrijfwijzen. De eerste staat in het bestand met de bedrijfsmiddelen en zegt "hier is een nieuw object". De tweede staat in het bestand met de toestand en geeft meer feiten over een object dat je al kent:

```xml
<!-- Equipment file: here is a new object. -->
<cim:Breaker rdf:ID="_7b87dfc6-4aa5-474d-939c-f6769c447758">

<!-- State file: more facts about an object that you know. -->
<cim:Breaker rdf:about="#_7b87dfc6-4aa5-474d-939c-f6769c447758">
```

`rdf:ID` introduceert een object. `rdf:about` voegt iets toe aan een object uit een ander bestand. De `#` is geen vergissing: `rdf:ID="_7b…"` en `rdf:about="#_7b…"` betekenen hetzelfde, *als beide bestanden hetzelfde basisadres hebben*. De underscore staat er omdat een XML-identificatie niet met een cijfer mag beginnen.

Een tool die CIMXML kent, maakt van beide schrijfwijzen `urn:uuid:7b87dfc6-…`. Dat is de vorm die je in dit boek ziet. In bestanden voor CGMES 2.4.15 kun je ook identificaties vinden die geen UUID zijn. Dan moet een tool een ander adres maken.

## De valkuil {#the-trap}

CIMXML-bestanden geven geen basisadres op (`xml:base`). Een algemene RDF-tool neemt dan het eerstvolgende dat in aanmerking komt: de plaats van het bestand. Dit is Hammarvattnet, geladen met zo'n tool:

<cim-example src="same-breaker-twice.rq"></cim-example>

Geen enkele vermogensschakelaar heeft een stand. Er is ook geen foutmelding. De data is volledig, maar elke vermogensschakelaar bestaat twee keer: één keer als `file:///models/Svedala_EQ.xml#_7b87…` en één keer als `file:///models/Svedala_SSH.xml#_7b87…`. Voor RDF zijn twee verschillende IRI's twee verschillende dingen, tot iemand iets anders zegt.

Het deel na `#_` is nog wel hetzelfde, dus we kunnen de koppeling redden:

<cim-example src="compare-identifiers.rq"></cim-example>

Dit is eerste hulp en geen genezing. Het is traag bij grote modellen, en elke query heeft het nodig. De genezing is: geef de parser één vast basisadres voor alle bestanden van een model.

::: tip Probeer het zelf
Verander in het voorbeeld met de lege standen `SELECT ?name ?open` in `SELECT ?breaker ?open`. Nu zie je het volledige adres. Had je het probleem zonder dat adres gevonden?
:::

## Twee keer opgeschreven, en verschillend {#written-twice-and-different}

Het model herhaalt de identificatie als waarde, `cim:IdentifiedObject.mRID`. Elk object noemt zijn nummer dus twee keer. Zijn die twee het altijd eens? Laten we het alle grafen vragen:

<cim-example src="mrid-differs.rq"></cim-example>

Bij één object niet. Het is een grenspunt, en dit is een klein foutje in de gepubliceerde testdata. Het model werkt toch, want alle verwijzingen gebruiken de identificatie van het object en niet de waarde. Een programma dat op de waarde koppelt, komt in de problemen.

## Drie gewoonten {#three-habits}

- Koppel op identificatie. Toon de naam aan mensen, maar koppel er nooit op.
- Geeft een koppeling niets terug? Bekijk dan eerst de ruwe IRI's van beide kanten.
- Maak niet bij elke export een nieuwe mRID. Een nieuwe identificatie betekent een nieuw object voor iedereen die het bestand ontvangt.

*Bron: ENTSO-E RDF-Syntax User Guide, versie 2.0.0, over `rdf:ID`, `rdf:about` en `xml:base`.*

Volgende: [Klassen en overerving](./classes)
