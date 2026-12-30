---
original: "fb6bcf699f8d"
---

# Ein Netz, viele Profile

Die Profile kennen Sie aus der [Einführung](./exchange): EQ ist das, was wir gebaut haben, SSH das, was wir annehmen, TP das, was elektrisch ein einziger Punkt ist, und SV das, was die Berechnung ergeben hat. Jedes hat seinen eigenen Graphen. Das sind alle Graphen von Svedala und seinen Wörterbüchern, jeweils mit der Anzahl der Objekte:

<cim-example src="list-graphs.rq"></cim-example>

Der erste Teil eines Namens sagt, wofür die Daten da sind, der zweite ist das Profil. `cgmes:model:EQ` ist ein Netz. `cgmes:common:EQ` enthält [Objekte, die sich alle Netze teilen](./boundaries#a-model-with-holes), zum Beispiel die Standardspannungen. `cgmes:boundary:EQ` ist die [Grenze zwischen zwei Netzen](./boundaries).

## Ein Join über mehrere Profile {#join-across-profiles}

Wie viel Leistung nimmt die Last in Hammarvattnet auf, und bei welcher Spannung? Der Name steht in EQ, die Last in SSH, der Knoten in TP und die Spannung in SV. Keine einzelne Datei kann das beantworten.

<cim-example src="join-profiles.rq"></cim-example>

Die Arbeit machen die Variablen. `?consumer` steht in EQ und SSH, `?terminal` in EQ und TP und `?b` in TP und SV. Das klappt, weil alle Profile dieselben Identifikatoren verwenden.

::: tip Zum Ausprobieren
Verschieben Sie die Zeile mit `cim:EnergyConsumer.p` aus dem SSH-Graphen in die geschweiften Klammern des EQ-Graphen. Null Zeilen. Die Eigenschaft gibt es, aber sie steht im falschen Ordner. Wenn eine Abfrage nichts liefert, sollte man immer das Profil prüfen.
:::

## Oder alles in einen Topf {#or-pour-everything-into-one-bowl}

Wenn die Herkunft egal ist, vereinigt `FROM` die Graphen für eine Abfrage. Das sind die größten Lasten von Svedala:

<cim-example src="merge-graphs.rq"></cim-example>

Kürzer, und ein Pfad kann jetzt durch alle Profile gehen. Der Preis: Man sieht nicht mehr, welches Profil was gesagt hat.

## Ordner oder ein Stapel? {#folders-or-one-pile}

`GRAPH` und `FROM` sehen ähnlich aus, aber sie entscheiden, was ein Pfad kann. Stellen Sie sich Ordner auf einem Schreibtisch vor:

```
GRAPH: look into one folder
┌─ EQ ─┐ ┌─ TP ─┐ ┌─ SV ────┐
│ load │ │ bus  │ │ voltage │
└──────┘ └──────┘ └─────────┘
A path cannot leave its folder.

FROM: put the pages on one pile
┌─ EQ + TP + SV ────────────┐
│ load ──► bus ──► voltage  │
└───────────────────────────┘
A path can walk through all.
```

- **`GRAPH`** öffnet einen Ordner. Alles in seinen geschweiften Klammern muss in diesem Ordner liegen, auch jeder Schritt eines Pfads. Um in einem anderen Ordner weiterzumachen, braucht man ein zweites `GRAPH` und eine Variable, die in beiden vorkommt.
- **`FROM`** nimmt die Seiten aus den genannten Ordnern und legt sie auf einen Stapel. Der Stapel ist der **Standardgraph** (default graph) der Abfrage. Ihn sieht ein Muster, um das kein `GRAPH` steht.

Die beiden vertragen sich nicht. Mit `FROM` liegen keine Ordner mehr auf dem Tisch, also findet ein `GRAPH` in derselben Abfrage nichts. Wer beides braucht, nennt die Ordner mit `FROM NAMED` noch einmal.

Findet ein Pfad nichts, ist die erste Frage: Liegen alle seine Schritte im selben Ordner?

::: tip Zum Ausprobieren
Entfernen Sie alle vier Zeilen mit `FROM`. Ohne `GRAPH` und ohne `FROM` sieht eine Abfrage nur den Standardgraphen, und der ist in diesem Buch leer. Manche Server zeigen stattdessen die Vereinigung aller Graphen. Das ist eine Einstellung, und sie erklärt so manches „Bei mir geht es aber“.
:::

## Zwei Profile, ein Objekt {#two-profiles-one-object}

Ein Objekt kann in mehreren Graphen stehen. Das sagen die Graphen über einen Leistungsschalter in Storfors:

<cim-example src="shared-objects.rq"></cim-example>

EQ und SSH sagen beide, dass er ein `cim:Breaker` ist. EQ kennt den Namen und die Normalstellung, SSH den aktuellen Schaltzustand. Vereinigt man die Graphen, wird aus der wiederholten Aussage eine einzige. RDF zählt nicht, wie oft jemand dasselbe sagt.

## Wer erzeugt, und wer beschreibt nur? {#who-creates-and-who-only-describes}

Sie möchten den Leistungsschalter bearbeiten oder einfach alle Leistungsschalter zählen. Welchen der beiden Graphen fragt man? Schön wäre es, wenn die Daten sagen würden, dass der Leistungsschalter in EQ zur Welt kommt und SSH nur etwas ergänzt.

Die Wörterbücher wissen es. Eine Klasse, die Objekte haben kann, trägt die Markierung `uml:concrete`. Wenn das Profil nur Fakten zu Objekten von anderswo ergänzt, trägt die Klasse zusätzlich das Wort `Description`:

<cim-example src="who-creates.rq"></cim-example>

EQ erzeugt Leistungsschalter, und SSH beschreibt sie. Ein Verbindungsknoten kommt aus EQ oder aus einer Boundary, die ihr eigenes Wörterbuch EQBD hat. TP sagt dann, zu welchem topologischen Knoten er gehört. Der topologische Knoten selbst entsteht erst in TP.

Für Programme ist das ein sehr nützlicher Trick. Eine Eigenschaft wie `cim:IdentifiedObject.name` steht in vielen Profilen. Ein Formular, das sie für jedes Profil einmal zeigt, verwirrt alle. Fragt man das Profil, das das Objekt erzeugt, bekommt man ein Objekt mit einem Namen. Genau das macht unsere [Weboberfläche](https://github.com/arne-bdt/cimnemom).

Verknüpfen wir nun die Wörterbücher mit den Daten. Wie viele Objekte erzeugt jeder Graph von Svedala?

<cim-example src="created-objects.rq"></cim-example>

Ein Blick auf SSH: Es beschreibt Tausende Objekte, wie es sein soll. Aber es scheint auch 279 Objekte zu erzeugen. Was erzeugt denn eine Annahme über das Netz?

<cim-example src="hidden-equipment.rq"></cim-example>

Nichts. Das sind Leitungen, Sammelschienen und Transformatoren aus EQ. SSH möchte sagen, ob sie in Betrieb sind, aber sein Wörterbuch hat keine Klasse für sie. Deshalb verwendet es die allgemeine Klasse `cim:Equipment`, und das veröffentlichte Wörterbuch markiert diese Klasse nicht als Beschreibung.

Mit etwas Logik lässt sich die Regel reparieren: Ein Profil, das Leistungsschalter nur beschreibt, kann nicht Betriebsmittel im Allgemeinen erzeugen, denn ein Leistungsschalter *ist* ein Betriebsmittel. Trägt eine Unterklasse die Markierung, behandelt man auch die Klasse so, als wäre sie markiert. In allen Profilen von CGMES 3.0 betrifft das nur diese eine Klasse.

::: tip Zum Ausprobieren
Ändern Sie in der ersten Abfrage dieses Abschnitts `cim:Breaker` in `cim:PowerTransformer`. Wo ist SSH? Jetzt ist klar, warum es `cim:Equipment` brauchte.
:::

*Quellen: IEC 61970-600-2 für die Profile; die Vokabulare von CGMES 3.0.*

Weiter: [Das Etikett lesen: der Modell-Header](./model-header)
