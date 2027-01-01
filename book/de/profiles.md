---
original: "8fbbfbd5115b"
---

# Ein Netz, viele Profile

Die Profile kennen Sie aus der [Einführung](./exchange): In EQ steht, was wir gebaut haben, in SSH, was wir annehmen, in TP, was elektrisch ein einziger Punkt ist, und in SV, was die Berechnung ergeben hat. Jedes Profil hat seinen eigenen Graphen. Hier sind alle Graphen von Svedala und seinen Wörterbüchern, jeweils mit der Anzahl der Objekte:

<cim-example src="list-graphs.rq"></cim-example>

Der erste Teil eines Namens sagt, wofür die Daten da sind, der zweite ist das Profil. `cgmes:model:EQ` ist ein Netz. `cgmes:common:EQ` enthält [Objekte, die sich alle Netze teilen](./boundaries#a-model-with-holes), zum Beispiel die Standardspannungen. `cgmes:boundary:EQ` ist die [Grenze zwischen zwei Netzen](./boundaries).

## Ein Join über mehrere Profile {#join-across-profiles}

Wie viel Leistung nimmt die Last in Hammarvattnet ab, und bei welcher Spannung? Der Name steht in EQ, die Last in SSH, der Knoten in TP und die Spannung in SV. Eine Datei allein kann das nicht beantworten.

<cim-example src="join-profiles.rq"></cim-example>

Die Arbeit erledigen die Variablen. `?consumer` kommt in EQ und SSH vor, `?terminal` in EQ und TP und `?b` in TP und SV. Das klappt, weil alle Profile dieselben Identifikatoren verwenden.

::: tip Zum Ausprobieren
Verschieben Sie die Zeile mit `cim:EnergyConsumer.p` aus dem SSH-Graphen in die geschweiften Klammern des EQ-Graphen. Jetzt kommen null Zeilen heraus. Die Eigenschaft gibt es zwar, aber die Abfrage sucht sie im falschen Ordner. Wenn eine Abfrage nichts liefert, prüfen Sie immer auch das Profil.
:::

## Oder alles in einen Topf {#or-pour-everything-into-one-bowl}

Wenn die Herkunft egal ist, vereinigt `FROM` mehrere Graphen für eine Abfrage. Das sind die größten Lasten von Svedala:

<cim-example src="merge-graphs.rq"></cim-example>

Das ist kürzer, und ein Pfad kann jetzt durch alle Profile laufen. Der Preis dafür: Sie sehen nicht mehr, was aus welchem Profil stammt.

## Ordner oder Stapel? {#folders-or-one-pile}

`GRAPH` und `FROM` sehen ähnlich aus, aber von ihnen hängt ab, wie weit ein Pfad kommt. Stellen Sie sich Ordner auf einem Schreibtisch vor:

```
GRAPH: in einen Ordner schauen
┌─ EQ ─┐ ┌─ TP ───┐ ┌─ SV ─────┐
│ Last │ │ Knoten │ │ Spannung │
└──────┘ └────────┘ └──────────┘
Ein Pfad bleibt in seinem Ordner.

FROM: alle Seiten auf einen Stapel legen
┌─ EQ + TP + SV ───────────────┐
│ Last ──► Knoten ──► Spannung │
└──────────────────────────────┘
Ein Pfad kommt überall hin.
```

- **`GRAPH`** öffnet einen Ordner. Alles in seinen geschweiften Klammern muss in diesem Ordner liegen, auch jeder Schritt eines Pfads. Um in einem anderen Ordner weiterzumachen, braucht man ein zweites `GRAPH` und eine Variable, die in beiden vorkommt.
- **`FROM`** nimmt die Seiten aus den genannten Ordnern und legt sie auf einen Stapel. Der Stapel ist der **Standardgraph** (default graph) der Abfrage. Dort sucht jedes Muster, das nicht in einem `GRAPH` steht.

Die beiden vertragen sich nicht. Mit `FROM` liegen keine Ordner mehr auf dem Tisch, also findet ein `GRAPH` in derselben Abfrage nichts. Wer beides braucht, nennt die Ordner mit `FROM NAMED` noch einmal.

Wenn ein Pfad nichts findet, fragen Sie sich zuerst: Liegen alle seine Schritte im selben Ordner?

::: tip Zum Ausprobieren
Entfernen Sie alle vier Zeilen mit `FROM`. Ohne `GRAPH` und ohne `FROM` sieht eine Abfrage nur den Standardgraphen, und der ist in diesem Buch leer. Manche Server zeigen stattdessen die Vereinigung aller Graphen. Das ist eine Einstellung, und sie erklärt so manches „Aber bei mir läuft es doch!“.
:::

## Zwei Profile, ein Objekt {#two-profiles-one-object}

Ein Objekt kann in mehreren Graphen stehen. Sehen wir nach, was sie über einen Leistungsschalter in Storfors sagen:

<cim-example src="shared-objects.rq"></cim-example>

EQ und SSH sagen beide, dass er ein `cim:Breaker` ist. EQ kennt den Namen und die Normalstellung, SSH den aktuellen Schaltzustand. Vereinigt man die Graphen, bleibt von der doppelten Aussage nur eine übrig. RDF zählt nicht, wie oft jemand dasselbe sagt.

## Wer erzeugt, und wer beschreibt nur? {#who-creates-and-who-only-describes}

Angenommen, Sie möchten diesen Leistungsschalter bearbeiten oder einfach alle Leistungsschalter zählen. Zwei Graphen kennen ihn. Welchen fragen Sie? Schön wäre es, wenn die Daten selbst verrieten, dass ein Leistungsschalter in EQ zur Welt kommt und SSH nur noch etwas über ihn ergänzt.

Die Wörterbücher verraten es tatsächlich. Eine Klasse, von der es Objekte geben kann, trägt dort die Markierung `uml:concrete`. Entstehen diese Objekte in einem anderen Profil, und dieses hier ergänzt nur Fakten, dann trägt die Klasse zusätzlich das Wort `Description`:

<cim-example src="who-creates.rq"></cim-example>

EQ erzeugt also die Leistungsschalter, und SSH beschreibt sie nur. Verbindungsknoten kommen aus EQ oder aus einer Boundary, die ihr eigenes Wörterbuch EQBD hat. TP sagt dann, zu welchem topologischen Knoten sie gehören. Die topologischen Knoten selbst entstehen erst in TP.

Für Programme ist das Gold wert. Eine Eigenschaft wie `cim:IdentifiedObject.name` steht in vielen Profilen, und ein Formular, das den Namen für jedes Profil noch einmal zeigt, verwirrt alle. Fragt das Programm nur das Profil, in dem das Objekt entsteht, bekommt es ein Objekt mit einem Namen. Genau so macht es unsere [Weboberfläche](https://github.com/arne-bdt/cimnemom/tree/main/backup).

Jetzt verknüpfen wir die Wörterbücher mit den Daten. Wie viele Objekte erzeugt jeder Graph von Svedala?

<cim-example src="created-objects.rq"></cim-example>

Sehen Sie sich die Zahlen für SSH an. Es beschreibt Tausende von Objekten, und so soll es auch sein. Aber angeblich erzeugt es auch 279. Was könnte eine Annahme über das Netz denn erzeugen?

<cim-example src="hidden-equipment.rq"></cim-example>

Nichts. Die 279 sind Leitungen, Sammelschienen und Transformatoren, und die gibt es alle schon in EQ. SSH will nur angeben, ob sie in Betrieb sind, kennt in seinem Wörterbuch aber keine Klasse für sie. Also nimmt es die allgemeine Klasse `cim:Equipment`, und ausgerechnet dort fehlt im veröffentlichten Wörterbuch das Wort `Description`.

Mit etwas Logik lässt sich diese Lücke schließen. Ein Leistungsschalter *ist* ein Betriebsmittel. Wenn ein Profil Leistungsschalter nur beschreibt, kann es also auch keine Betriebsmittel im Allgemeinen erzeugen. Für ein Programm heißt das: Steht `Description` bei einer Unterklasse, gilt es auch für die Klasse darüber. In allen Profilen von CGMES 3.0 ändert das nur bei dieser einen Klasse etwas.

::: tip Zum Ausprobieren
Ändern Sie in der ersten Abfrage dieses Abschnitts `cim:Breaker` in `cim:PowerTransformer`. Wo ist SSH geblieben? Jetzt wissen Sie, warum SSH auf `cim:Equipment` ausweichen muss.
:::

*Quellen: IEC 61970-600-2 für die Profile; die Vokabulare von CGMES 3.0.*

Weiter: [Das Etikett lesen: der Modell-Header](./model-header)
