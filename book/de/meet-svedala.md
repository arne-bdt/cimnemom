---
original: "160a1f8c70c0"
---

# Das ist Svedala

Willkommen in Svedala! Hier bleiben Sie bis zum Ende des Buches.

<SvedalaMap />

Svedala ist ein synthetisches Netz. ENTSO-E veröffentlicht es als Teil von ReliCapGrid, einer Sammlung von Modellen zum Testen von Software. Im Norden treiben Flüsse die Generatoren an, die meiste Leistung wird aber in der Mitte gebraucht. Also fließt sie nach Süden.

## Ein Rundgang {#take-the-tour}

Klicken Sie auf **Ausführen**. Wie die Abfrage funktioniert, ist erst einmal egal, dazu kommen wir später. Sie listet alle Umspannwerke (in der Schweiz: Unterwerke) mit ihrer Region auf.

<cim-example src="svedala-substations.rq"></cim-example>

Es sind 56. Die Regionen heißen Zonen: `ZON_NORR` ist der Norden, `ZON_MITT` die Mitte und `ZON_SYDVÄST` der Südwesten. Die beiden Zonen mit `TYPNÄT` im Namen sind typische regionale und lokale Netze mit 50 kV und 10 kV.

## Wer erzeugt die Leistung, und wer nimmt sie ab? {#who-makes-the-power-and-who-takes-it}

<cim-example src="power-balance.rq"></cim-example>

Die Abfrage zählt und addiert. Wie das geht, lernen Sie [später](./count-and-add). Eine negative Zahl bedeutet, dass Leistung *in das* Netz fließt. 33 Maschinen liefern also 9.073 MW. Die 73 Lasten nehmen 8.243 MW ab, und 623 MW fließen über sieben Leitungen zu den Nachbarn.

Das geht nicht auf. Es fehlen etwa 208 MW. Wo sind sie geblieben?

<cim-example src="svedala-losses.rq"></cim-example>

Mit dieser Leistung heizen Leitungen und Transformatoren die Luft um sich herum. Das nennt man **Netzverluste**. Damit ist fast alles erklärt, und ganz nebenbei haben Sie Ihre erste Plausibilitätsprüfung an einem Netzmodell gemacht.

## Ihr Heimat-Umspannwerk {#meet-your-home-substation}

56 Umspannwerke kann sich niemand merken, ein einzelnes kleines schon. Ganz unten auf der Karte, am Ende einer dünnen Leitung, liegt Hammarvattnet:

<HammarvattnetDiagram />

Hier kommen zwei Leitungen mit 50 kV an, und ein Transformator setzt die Spannung auf 10 kV herab. Auf der 10-kV-Seite erzeugt ein kleiner Wasserkraftgenerator 4,2 MW, eine Last nimmt 0,75 MW ab, und der Rest fließt hinaus ins Netz.

Hierher kommen wir immer wieder zurück: Wir suchen die Leistungsschalter, gehen durch die Station, planen eine Instandhaltung und machen gegen Ende sogar etwas kaputt.

::: tip Zum Ausprobieren
Ändern Sie in der ersten Abfrage `ORDER BY DESC(?voltageLevels) ?substation` in `ORDER BY ?region ?substation`. Welche Region hat die meisten Umspannwerke?
:::

Weiter: [Objekte, Klassen und Assoziationen](./objects)
