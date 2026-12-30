---
original: "7bf28eb791f5"
---

# Stuur alleen de wijzigingen

Het coördinatiecentrum Jotunheim heeft de netten samengevoegd. Nu past het de uitwisselingen aan de grenzen aan, en meldt het resultaat aan Svedala. De nieuwe toestand van Svedala heeft 15.891 uitspraken. Van de oude zijn er twintig veranderd. Sturen we alles opnieuw?

IEC 61970-552 heeft een kleinere envelop: het verschilmodel (difference model). Dat heeft twee lijsten.

- `dm:reverseDifferences`: uitspraken die waar waren en dat niet meer zijn. Verwijder ze.
- `dm:forwardDifferences`: uitspraken die vanaf nu waar zijn. Voeg ze toe.

```xml
<dm:DifferenceModel rdf:about="urn:uuid:5be95f39-9369-4e53-b665-f28af861a72e">
  <md:Model.Supersedes rdf:resource="urn:uuid:059a126a-83f5-4f6e-b591-130ffc4503c1"/>
  <dm:reverseDifferences rdf:parseType="Statements">
    <rdf:Description rdf:about="#_7b87dfc6-4aa5-474d-939c-f6769c447758">
      <cim:Switch.open>false</cim:Switch.open>
    </rdf:Description>
  </dm:reverseDifferences>
  <dm:forwardDifferences rdf:parseType="Statements">
    <rdf:Description rdf:about="#_7b87dfc6-4aa5-474d-939c-f6769c447758">
      <cim:Switch.open>true</cim:Switch.open>
    </rdf:Description>
  </dm:forwardDifferences>
</dm:DifferenceModel>
```

Dit is maar een schets, en er ontbreken eigenschappen in de header. RDF kent geen "update": een wijziging is altijd één uitspraak eruit en één uitspraak erin.

De waarde `Statements` voor `rdf:parseType` is een bijzonderheid van CIMXML. Volgens de regels van RDF/XML leest een algemene tool de inhoud als één stuk XML-tekst, en niet als triples. Je hebt een tool nodig die verschilmodellen kent.

## Vind het verschil {#find-the-difference}

In dit voorbeeld stuurt Jotunheim volledige modellen. Dus berekenen we het verschil: alles in de nieuwe toestand wat niet in de oude staat.

<cim-example src="make-difference.rq"></cim-example>

`MINUS` haalt alles weg wat het vindt. Er blijven zestien uitspraken over om toe te voegen. Verwissel de twee grafen, en je krijgt de twintig uitspraken om te verwijderen. We hebben beide lijsten in hun eigen graaf opgeslagen, `cgmes:forward:SSH` en `cgmes:reverse:SSH`. Naast elkaar, met namen erbij, vertellen ze het verhaal:

<cim-example src="compare-states.rq"></cim-example>

Jotunheim heeft het vermogen op elk grenspunt veranderd. Het heeft twee regelingen ingeschakeld. En het heeft twee grenswaarden geschrapt, `Limit_export` en `Limit_import`. Die hebben een oude waarde en geen nieuwe.

## Pas het toe {#apply-it}

De nieuwe toestand is de oude, zonder de verwijderde uitspraken, plus de toegevoegde. Deze query past het verschil toe en toont de grenspunten:

<cim-example src="apply-difference.rq"></cim-example>

::: tip Probeer het zelf
Vergeet het verwijderen eens. Haal de hele regel met `FILTER NOT EXISTS` weg. Nu heeft elk grenspunt twee waarden voor `p` tegelijk. RDF vindt dat niet erg. Je loadflow wel. Een [regel](./validity) met `sh:maxCount 1` haalt dat eruit.
:::

## Controleer voordat je toepast {#check-before-you-apply}

Een verschil past maar bij één oud model. Elke uitspraak die het verwijdert, moet er staan, en elke uitspraak die het toevoegt, moet nieuw zijn. Deze query telt de problemen:

<cim-example src="check-difference.rq"></cim-example>

Geen rijen, geen problemen. Maar wat als iemand hetzelfde verschil twee keer toepast?

::: tip Probeer het zelf
Vervang `cgmes:model:SSH` in beide filters door `cgmes:model:SSH:Jotunheim`. Dat is de toestand *na* de wijziging. Nu zijn alle 36 uitspraken een probleem.
:::

Zonder zijn exacte basis is een verschil niets waard. Dus:

- Lees `md:Model.Supersedes`, en zorg dat je precies dit model hebt.
- Voer de controle hierboven uit.
- Valideer het *resultaat*. Het verschil alleen is nooit een compleet model.

## Wanneer loont het? {#when-is-it-worth-it}

Verschillen zijn aantrekkelijk voor grote modellen met kleine wijzigingen. Ze maken de ontvanger ook verantwoordelijk voor de geschiedenis: raak er één kwijt, en alles daarna is fout. Een volledig model is groter, maar je kunt er altijd mee beginnen. Vraag je partners wat ze ondersteunen voordat je voor verschillen kiest.

*Bronnen: IEC 61970-552; ENTSO-E CGM Building Process Implementation Guide, versie 2.0, over het toepassen van verschilbestanden. De twee lijsten zijn voor dit boek berekend uit de twee gepubliceerde toestanden.*

Volgende: [Twee mensen, één net](./parallel-plans)
