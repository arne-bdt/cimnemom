---
original: "309647c3c5f0"
---

# Controleer de vermogensschakelaars

Tot nu toe zocht je zelf naar problemen. Je las een tabel en zag dat er iets vreemds aan de hand was. Een computer kijkt nergens van op. Die heeft een regel nodig.

SHACL is een taal voor zulke regels. Een regel heet een shape. Deze shape zegt: elke vermogensschakelaar heeft precies één waarde voor `cim:Switch.open`, en die waarde is waar of onwaar.

<cim-example src="breaker-shape.ttl"></cim-example>

Geen bevindingen. Alle 439 vermogensschakelaars van Svedala voldoen aan de regel.

## Lees de shape {#read-the-shape}

- `sh:targetClass cim:Breaker`: controleer elke vermogensschakelaar.
- `sh:path cim:Switch.open`: kijk naar deze eigenschap.
- `sh:minCount 1` en `sh:maxCount 1`: er moet precies één waarde zijn.
- `sh:datatype xsd:boolean`: die moet waar of onwaar zijn.
- `sh:message`: meld dit als het misgaat.

Onder de shape staat een lijst van grafen. De regel ziet alleen de data in die grafen en behandelt die als één geheel. We hebben er twee nodig: EQ en SSH. Hier wisten we dat. [Later](./validity#who-tells-you-which-graphs) zie je hoe een programma dat kan uitzoeken.

## Maak eens iets stuk {#break-it}

Een controle die niets vindt, is saai. En verdacht: werkt ze eigenlijk wel? Verander iets en kijk wat er gebeurt.

- Verander `cim:Switch.open` in `cim:Switch.opne`. Nu zakt elke vermogensschakelaar voor de controle. De shape kan niet weten dat je een typefout hebt gemaakt. Ze ziet alleen dat geen enkele vermogensschakelaar een waarde voor deze eigenschap heeft. De tabel toont het object dat de regel overtreedt (het focusknooppunt), het soort regel, en de eigenschap.
- Druk op **Herstellen**. Verander `cim:Breaker` in `cim:Braker`. Geen bevindingen. Dat is de gevaarlijke versie van dezelfde typefout: een shape die niets controleert, slaagt altijd.
- Druk op **Herstellen**. Haal `cgmes:model:SSH` uit de lijst van grafen. Weer zakt elke vermogensschakelaar. Met de data is niets mis, maar de regel krijgt die niet meer te zien.

Het tweede geval is de reden voor een goede gewoonte: test elke nieuwe regel ook met data die hoort te zakken.

Volgende: [Wat betekent "geldig"?](./validity)
