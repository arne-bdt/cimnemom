---
original: "cb7836eeb63b"
---

# Das ist Svedala

Das ist Svedala. Hier verbringen Sie den Rest des Buches.

<SvedalaMap />

Svedala ist ein synthetisches Netz. ENTSO-E veröffentlicht es als Teil von ReliCapGrid, einer Sammlung von Modellen zum Testen von Software. Im Norden treiben Flüsse die Generatoren an. Die Mitte braucht am meisten Leistung. Also fließt die Leistung nach Süden.

## Ein Rundgang {#take-the-tour}

Klicken Sie auf **Ausführen**. Wie die Abfrage funktioniert, ist erst einmal egal, das kommt später. Diese hier listet alle Umspannwerke (in der Schweiz: Unterwerke) mit ihrer Region auf.

<cim-example src="svedala-substations.rq"></cim-example>

Es sind 56. Die Regionen heißen Zonen: `ZON_NORR` ist der Norden, `ZON_MITT` die Mitte und `ZON_SYDVÄST` der Südwesten. Die beiden Zonen mit `TYPNÄT` sind typische regionale und lokale Netze mit 50 kV und 10 kV.

## Wer erzeugt die Leistung, und wer nimmt sie ab? {#who-makes-the-power-and-who-takes-it}

<cim-example src="power-balance.rq"></cim-example>

Die Abfrage zählt und addiert. Wie das geht, kommt [später](./count-and-add). Eine negative Zahl bedeutet, dass Leistung *in das* Netz eingespeist wird. 33 Maschinen liefern also 9.073 MW. Die 73 Lasten nehmen 8.243 MW ab, und 623 MW verlassen Svedala über sieben Leitungen zu den Nachbarn.

Das geht nicht auf. Es fehlen etwa 208 MW. Wo sind sie?

<cim-example src="svedala-losses.rq"></cim-example>

Die fehlende Leistung heizt die Luft rund um Leitungen und Transformatoren. Damit ist fast alles erklärt, und Sie haben gerade Ihre erste Plausibilitätsprüfung an einem Netzmodell gemacht.

## Ihr Heimat-Umspannwerk {#meet-your-home-substation}

Ein Netz mit 56 Umspannwerken kann niemand auswendig kennen. Eine einzelne kleine Station schon. Ganz unten auf der Karte, am Ende einer dünnen Linie, liegt Hammarvattnet:

<HammarvattnetDiagram />

Zwei Leitungen kommen mit 50 kV an. Ein Transformator bringt die Spannung auf 10 kV herunter. Dort erzeugt ein kleiner Wasserkraftgenerator 4,2 MW, eine Last nimmt 0,75 MW ab, und der Rest geht hinaus ins Netz.

An diesen Ort kommen wir immer wieder zurück: Wir suchen seine Leistungsschalter, gehen durch ihn hindurch, planen dort eine Instandhaltung und machen ihn gegen Ende kaputt.

::: tip Zum Ausprobieren
Ändern Sie in der ersten Abfrage `ORDER BY DESC(?voltageLevels) ?substation` in `ORDER BY ?region ?substation`. Welche Region hat die meisten Umspannwerke?
:::

Weiter: [Objekte, Klassen und Assoziationen](./objects)
