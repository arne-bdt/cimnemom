---
original: "309647c3c5f0"
---

# Controleer de vermogensschakelaars

Tot nu toe zocht je zelf naar problemen. Je las een tabel en merkte dat er iets vreemd was. Een machine kan niet verbaasd zijn. Ze heeft een regel nodig.

SHACL is een taal voor zulke regels. Een regel heet een shape. Deze shape zegt: elke vermogensschakelaar heeft precies één waarde voor `cim:Switch.open`, en die waarde is waar of onwaar.

<cim-example src="breaker-shape.ttl"></cim-example>

Geen bevindingen. Alle 439 vermogensschakelaars van Svedala voldoen aan de regel.

## Lees de shape {#read-the-shape}

- `sh:targetClass cim:Breaker`: controleer elke vermogensschakelaar.
- `sh:path cim:Switch.open`: kijk naar deze eigenschap.
- `sh:minCount 1` en `sh:maxCount 1`: er moet precies één waarde zijn.
- `sh:datatype xsd:boolean`: die moet waar of onwaar zijn.
- `sh:message`: zeg dit als het misgaat.

Onder de shape staat een lijst van grafen. De regel ziet alleen de data in die grafen, en ziet ze als één geheel. We hebben er twee nodig: EQ en SSH. Hier wisten we dat. [Later](./validity#who-tells-you-which-graphs) zie je hoe een programma dat kan uitzoeken.

## Maak het stuk {#break-it}

Een controle die niets vindt, is saai, en verdacht. Werkt ze eigenlijk wel? Verander iets en kijk wat er gebeurt.

- Verander `cim:Switch.open` in `cim:Switch.opne`. Nu zakt elke vermogensschakelaar voor de controle. De shape kan niet weten dat je een typefout hebt gemaakt. Ze ziet alleen dat niets een waarde voor deze eigenschap heeft. De tabel toont het object dat de regel overtreedt (het focusknooppunt), het soort regel, en de eigenschap.
- Druk op **Herstellen**. Verander `cim:Breaker` in `cim:Braker`. Geen bevindingen. Dat is de gevaarlijke versie van dezelfde typefout: een shape die niets controleert, slaagt altijd.
- Druk op **Herstellen**. Haal `cgmes:model:SSH` uit de lijst van grafen. Weer zakt elke vermogensschakelaar. De data is in orde, maar de regel kan haar niet zien.

Het tweede geval is de reden voor een goede gewoonte: test elke nieuwe regel met data die de controle niet mag doorstaan.

Volgende: [Wat betekent "geldig"?](./validity)
