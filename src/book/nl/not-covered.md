---
original: "2fa01e6143da"
---

# Wat niet in dit boek staat

Dit boek legt uit hoe je een netmodel voor een loadflow leest, bevraagt en controleert. CIM en CGMES kunnen meer. Hier staat wat we hebben weggelaten en waar je het vindt.

## Delen van CGMES {#parts-of-cgmes}

| Onderwerp | Wat het is | Waar je het vindt |
|---|---|---|
| Kortsluiting (SC) | Extra waarden bij dezelfde bedrijfsmiddelen, bijvoorbeeld de homopolaire weerstand (nulweerstand) van een lijn | Het woordenboek `cgmes:schema:SC` zit in dit boek, dus daar kun je [vragen aan stellen](./dictionary). In de data van Svedala zitten zulke waarden niet. |
| Dynamica (DY) | Hoe machines en regelaars zich gedragen in de seconden na een fout in het net | [Toepassingsprofielen voor CGMES 3.0](https://github.com/entsoe/CGMES-AP) |
| Bedrijfsvoering (OP) | Metingen, en hun koppeling met de bedrijfsmiddelen | Het woordenboek `cgmes:schema:OP` zit in dit boek, maar er is geen data bij |
| Gelijkstroom | Converters en lijnen voor gelijkstroom. Hun klassen staan in EQ, en hun instelwaarden staan in SSH. | In de woordenboeken. Svedala heeft alleen wisselstroom. |
| Tekeningen en kaarten (DL, GL) | We [leggen alleen uit waar ze voor zijn](./exchange#a-drawing-and-a-map). | In dezelfde toepassingsprofielen |
| Uitwisseling van een gebied | `cim:ControlArea` en `cim:TieFlow` zeggen hoeveel vermogen een gebied moet importeren of exporteren. | In het woordenboek, maar lees eerst de waarschuwing hieronder. |

::: warning Het teken van de netto-uitwisseling
Volgens het vocabulaire betekent een positieve `cim:ControlArea.netInterchange` import. Volgens de ENTSO-E-handleiding voor het gemeenschappelijke netwerkmodel betekent een positieve nettopositie juist export. De data van Svedala houdt zich aan het vocabulaire: het net exporteert 623 MW, en de waarde is −622,5. Maak een afspraak met je partner voordat je deze waarde gebruikt.
:::

## Rondom CGMES {#around-cgmes}

- **Processen van de netcodes.** Uitvalsituaties, remediërende maatregelen, programma's en de beschikbaarheid van bedrijfsmiddelen hebben hun eigen profielen, de [netcodeprofielen](https://github.com/entsoe/NC-AP). Die verwijzen met [identificaties](./identity) naar de objecten van EQ. Wij gebruiken alleen de klassen voor [grenspunten](./boundaries).
- **Laagspanning en afzonderlijke fasen.** CGMES beschrijft netten met drie symmetrisch belaste fasen. CIM heeft meer klassen voor distributienetten, in de reeks IEC 61968.
- **Markten.** Die komen aan bod in de reeks IEC 62325.
- **Oudere modellen.** Op de pagina over je eigen net vind je de [verschillen met CGMES 2.4.15](./own-data#older-models).

## Waar dit boek helemaal niet over gaat {#not-a-subject-of-this-book-at-all}

- **De wiskunde van een loadflow.** We [lezen alleen het resultaat](./power-flow).
- **Een test van je software.** ENTSO-E heeft daar een regeling voor, de [conformiteitsbeoordeling](https://www.entsoe.eu/data/cim/cim-conformity-and-interoperability/).
- **De regels waar je je aan moet houden.** We noemen enkele documenten, maar alleen de actuele versie van elk document telt. De meeste staan in de [CGMES-bibliotheek](https://www.entsoe.eu/data/cim/cim-for-grid-models-exchange/) van ENTSO-E.

*Bronnen: de vocabulaires van CGMES 3.0; ENTSO-E CGM Building Process Implementation Guide, versie 2.0, over de nettopositie; de gelinkte pagina's van ENTSO-E.*
