---
original: "5fbf246afa74"
---

# Stuur alleen de wijzigingen

Het coördinatiecentrum Jotunheim heeft de netten samengevoegd. Nu stemt het de uitwisselingen aan de grenzen op elkaar af en meldt het resultaat aan Svedala. De nieuwe toestand van Svedala telt 15.891 triples. Van de oude zijn er maar twintig veranderd. Sturen we dan toch alles opnieuw?

Voor zulke gevallen heeft IEC 61970-552 een kleinere envelop: het verschilmodel (difference model). Daar zitten twee lijsten in:

- `dm:reverseDifferences`: triples die waar waren en dat nu niet meer zijn. Haal ze weg.
- `dm:forwardDifferences`: triples die vanaf nu waar zijn. Voeg ze toe.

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

Dit is maar een schets: in de header ontbreken nog een paar eigenschappen. RDF kent geen "update". Om een waarde te veranderen, haal je één triple weg en zet je er een andere voor in de plaats.

De waarde `Statements` voor `rdf:parseType` is een bijzonderheid van CIMXML. Volgens de regels van RDF/XML leest een algemene tool de inhoud als één stuk XML-tekst, en niet als triples. Je hebt dus een tool nodig die verschilmodellen kent.

## Zoek de verschillen {#find-the-difference}

In dit voorbeeld stuurt Jotunheim volledige modellen. Het verschil berekenen we dus zelf: alles wat wel in de nieuwe toestand staat, maar niet in de oude.

<cim-example src="make-difference.rq"></cim-example>

`MINUS` haalt alles weg wat al in de oude toestand stond. Er blijven zestien triples over die we moeten toevoegen. Wissel de twee grafen om en je krijgt de twintig triples die weg moeten. We hebben elke lijst in een eigen graaf opgeslagen, `cgmes:forward:SSH` en `cgmes:reverse:SSH`. Zet je ze naast elkaar, met de namen erbij, dan zie je wat er is gebeurd:

<cim-example src="compare-states.rq"></cim-example>

Jotunheim heeft het vermogen op elk grenspunt veranderd en twee regelingen ingeschakeld. Ook zijn er twee grenswaarden geschrapt, `Limit_export` en `Limit_import`. Die hebben wel een oude waarde, maar geen nieuwe.

## Verwerk het verschil {#apply-it}

De nieuwe toestand is de oude, min de verwijderde triples, plus de toegevoegde. Deze query verwerkt het verschil en toont de grenspunten:

<cim-example src="apply-difference.rq"></cim-example>

::: tip Probeer het zelf
Vergeet het verwijderen eens. Haal de hele regel met `FILTER NOT EXISTS` weg. Nu heeft elk grenspunt twee waarden voor `p` tegelijk. RDF maalt er niet om. Je loadflow wel. Een [regel](./validity) met `sh:maxCount 1` haalt zo'n fout eruit.
:::

## Controleer eerst, verwerk daarna {#check-before-you-apply}

Een verschil past maar bij één oud model. Wat het verwijdert, moet er ook echt staan, en wat het toevoegt, moet nieuw zijn. Deze query telt de problemen:

<cim-example src="check-difference.rq"></cim-example>

Geen rijen, geen problemen. Maar wat als iemand hetzelfde verschil twee keer verwerkt?

::: tip Probeer het zelf
Vervang `cgmes:model:SSH` in beide filters door `cgmes:model:SSH:Jotunheim`. Dat is de toestand *na* de wijziging. Nu zijn alle 36 triples een probleem.
:::

Een verschil is niets waard zonder precies het model waarvoor het is gemaakt. Daarom:

- Lees `md:Model.Supersedes` en zorg dat je precies dat model hebt.
- Voer de controle hierboven uit.
- Valideer het *resultaat*. Een verschil op zichzelf is nooit een compleet model.

## Wanneer is het de moeite waard? {#when-is-it-worth-it}

Verschillen zijn aantrekkelijk voor grote modellen met kleine wijzigingen. Maar de ontvanger moet dan wel zelf de geschiedenis bijhouden: raakt er één verschil zoek, dan klopt alles daarna niet meer. Een volledig model is groter, maar daar kun je altijd mee beginnen. Vraag je partners wat ze ondersteunen voordat je voor verschillen kiest.

*Bronnen: IEC 61970-552; ENTSO-E CGM Building Process Implementation Guide, versie 2.0, over het verwerken van verschilbestanden. De twee lijsten zijn voor dit boek berekend uit de twee gepubliceerde toestanden.*

Volgende: [Twee mensen, één net](./parallel-plans)
