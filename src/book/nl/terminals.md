---
original: "6ed7271746e4"
---

# Terminals en knooppunten

Een lijn kent haar buren niet. Een vermogensschakelaar weet niet welke lijn hij beveiligt. Hoe weet een model dan wat met wat verbonden is?

Denk aan stekkers en stekkerdozen.

- Elk bedrijfsmiddel heeft **terminals**. Dat zijn de stekkers. Een vermogensschakelaar heeft er twee, een lijn heeft er twee, een belasting heeft er één.
- Een **verbindingsknooppunt** (connectivity node) is de stekkerdoos. Alles wat in hetzelfde knooppunt zit, is met elkaar verbonden, zonder enige weerstand ertussen.

<PlugsAndSockets />

Dit is hetzelfde deel van ons thuisstation als tabel, met één rij voor elke stekker:

<cim-example src="hammarvattnet-terminals.rq"></cim-example>

Lees de tabel van onder naar boven. Er zitten vier stekkers in het knooppunt ST3_A10_HAMMARVA: een van de rail, en een van elk van de drie vermogensschakelaars. Neem nu één schakelaar, `FS10-ST3_LAST-S`. Kant 2 daarvan zit in het knooppunt $BUS_1531, samen met de belasting ST3_T1_LAST. De weg van de rail naar de belasting is dus:

```
ST3_A10_HAMMARVA ── vermogensschakelaar FS10-ST3_LAST-S ── $BUS_1531 ── belasting ST3_T1_LAST
```

Vergelijk dit met de rechterhelft van het [schema](./meet-svedala#meet-your-home-substation). Het is dezelfde informatie. Het schema is voor jou, de tabel voor de computer.

## Waarom zo ingewikkeld? {#why-so-complicated}

Een rechtstreekse verwijzing van de vermogensschakelaar naar de belasting zou korter zijn. Maar dat is niet goed genoeg:

- In een knooppunt passen willekeurig veel stekkers. Voor tien dingen aan een rail zou je 45 rechtstreekse verwijzingen nodig hebben.
- Een vermogensschakelaar heeft twee kanten, en het maakt uit welke kant welke is. Daarom heeft een stekker een nummer, `cim:ACDCTerminal.sequenceNumber`.
- De interessante meetwaarden horen bij de stekkers. Een lijn heeft aan elk uiteinde een ander vermogen, omdat er onderweg wat verloren gaat.

Daarom is de terminal het meest voorkomende object in het model.

## De pijlen wijzen van de terminal af {#the-arrows-point-away-from-the-terminal}

De terminal kent zijn bedrijfsmiddel (`cim:Terminal.ConductingEquipment`) en zijn knooppunt (`cim:Terminal.ConnectivityNode`). Het bedrijfsmiddel en het knooppunt weten niets van de terminal. Dat is typisch CIM, en het verrast bijna iedereen. Gelukkig kan een query een pijl in beide richtingen volgen.

::: tip Probeer het zelf
Kijk ook eens aan de andere kant van de transformator. Verander `"HAMMARVATT_G_ST3"` in `"HAMMARVATT_5_ST3"`. Je vindt de uiteinden van twee lijnen. Hoe heten ze?
:::

*Bron: beschrijvingen van de klassen in de vocabulaires van CGMES 3.0.*

Volgende: [Van één net naar het geheel](./exchange)
