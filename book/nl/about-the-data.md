---
original: "764263ac9b1a"
---

# Over de data

## Svedala en zijn buren {#svedala-and-its-neighbours}

De netmodellen in dit boek komen uit **ReliCapGrid**, een verzameling synthetische testmodellen. "Synthetisch" betekent dat niemand er een echt station mee kan terugvinden.

> ReliCapGrid (Reliability Capacity Grid), © ENTSO-E, [github.com/entsoe/ReliCapGrid](https://github.com/entsoe/ReliCapGrid), licentie [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). Delen van dit werk zijn gebaseerd op het Svedala-model van [Svenska kraftnät](https://www.svk.se/), gepubliceerd onder CC BY-SA 4.0.

ENTSO-E heeft dit boek niet gecontroleerd en onderschrijft het niet.

| Naam in de voorbeelden | Inhoud | Gewijzigd? |
|---|---|---|
| `svedala` | Het complete model: bedrijfsmiddelen, toestand, topologie, resultaten, gemeenschappelijke data en twee boundaries | Alleen het formaat |
| `belgovia` | De buur, zonder zijn boundaries met andere netten | Alleen het formaat |
| `jotunheim` | De bijgewerkte toestand van Svedala, van het coördinatiecentrum | Het formaat. De twee lijsten met het verschil hebben we berekend. |
| `storfors` | Eén station van Svedala | Het is een klein deel, en er is niets toegevoegd |
| `broken` | Het station Hammarvattnet | **We hebben er fouten in gezet** |
| `plans` | Het station Hammarvattnet, met de plannen van Ada en Ben | **We hebben de plannen verzonnen** |
| `no-base`, `no-types` | Kleine delen, zoals ze overkomen bij een tool die CGMES niet kent | **We hebben identificaties en datatypes veranderd** |

"Alleen het formaat" betekent: we hebben CIMXML naar TriG omgezet, elke waarde het juiste datatype gegeven, en elk model in twee [grafen](./what-is-rdf#folders-for-triples) gezet, één voor de header en één voor de inhoud. De bestanden hebben dezelfde licentie als het origineel.

## De woordenboeken {#the-dictionaries}

Onder de naam `schema` vind je de vocabulaires van CGMES 3.0, en onder `profiles` de [beschrijvingen van de profielen](./validity#who-tells-you-which-graphs). Beide komen uit de [ENTSO-E Application Profiles Library](https://github.com/entsoe/CGMES-AP), copyright 2025 The Apache Software Foundation, licentie [Apache 2.0](https://www.apache.org/licenses/LICENSE-2.0). We hebben alleen het formaat veranderd.

## Doe het zelf {#do-it-yourself}

Een [script](https://github.com/arne-bdt/cimnemom/blob/main/book/tools/book_data.py) maakt alle bestanden uit de originelen. De volledige licentie-informatie staat in <a href="./data/LICENSE.txt" target="_self">LICENSE.txt</a>.

Je kunt ook de originele CIMXML-bestanden downloaden en ze in [je eigen server](./own-data) laden.
