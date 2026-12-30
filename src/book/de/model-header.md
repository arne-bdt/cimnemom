---
original: "b4e58099835a"
---

# Das Etikett lesen: der Modell-Header

Sechs Dateien kommen per E-Mail. Sie heißen `final.xml`, `final2.xml` und so weiter. Welche gehören zusammen?

Auf Dateinamen ist kein Verlass. Jede CIMXML-Datei beginnt mit einem Header. Er ist so etwas wie das Etikett auf einem Marmeladenglas und in IEC 61970-552 definiert:

| Eigenschaft | Bedeutung |
|---|---|
| `md:Model.profile` | Das Profil des Inhalts, mit seiner Version |
| `md:Model.scenarioTime` | Der Zeitpunkt, den das Modell beschreibt |
| `md:Model.created` | Der Zeitpunkt, zu dem jemand die Datei geschrieben hat |
| `md:Model.version` | Eine Nummer für Menschen. Sie steigt, wenn sich der Inhalt ändert. |
| `md:Model.modelingAuthoritySet` | Wer für diesen Teil des Modells verantwortlich ist |
| `md:Model.DependentOn` | Die Modelle, die dieses hier braucht |
| `md:Model.Supersedes` | Die Modelle, die dieses hier ersetzt |

Der Identifikator des Headers ist der Identifikator des Modells. Auch er ist eine UUID. `DependentOn` und `Supersedes` verweisen darauf.

Ein Header spricht über ein Modell und nicht über ein Netz. Deshalb hat er hier seinen eigenen Graphen, zum Beispiel `cgmes:header:EQ`.

## Der Kette folgen {#follow-the-chain}

Das Ergebnis einer Lastflussberechnung ist für sich allein eine Liste von Spannungen an unbekannten Orten. Es braucht die Topologie, die Topologie braucht den Zustand, und der Zustand braucht die Betriebsmittel. Man beginnt beim Ergebnis und sammelt alles ein:

<cim-example src="follow-dependencies.rq"></cim-example>

Das Pluszeichen in `md:Model.DependentOn+` bedeutet „ein oder mehr Schritte“. So entsteht die vollständige Einkaufsliste, egal wie lang die Kette ist. Jeder Header steht in einem eigenen Graphen, und ein Pfad [kann seinen Graphen nicht verlassen](./profiles#folders-or-one-pile). Die fünf Zeilen mit `FROM` legen die Header deshalb auf einen Stapel. Dann kann der Pfad von einem Header zum nächsten gehen.

::: tip Zum Ausprobieren
Ändern Sie `"/StateVariables-EU/3.0"` in `"/Topology-EU/3.0"`. Die Liste wird eine Zeile kürzer. Welches Modell fehlt jetzt?
:::

## Zwei Unbekannte in der Liste {#two-strangers-in-the-list}

Zwei Zeilen haben keine Beschreibung, nur einen Identifikator. Fehlt etwas? Das Betriebsmittelmodell braucht sie, also suchen wir sie in allen Graphen:

<cim-example src="who-is-missing.rq"></cim-example>

Da sind sie: die beiden Boundary-Modelle. Ihre Namen haben wir nicht gefunden, weil ihre Header eine andere Sprache sprechen. Sie verwenden `dcat:Dataset` und `dcterms:description`, Wörter aus dem allgemeinen Vokabular für Datenkataloge. ENTSO-E beschreibt diese neuere Art von Header in einer eigenen Spezifikation. Eine Zeit lang werden Ihnen beide begegnen. Was in diesen beiden Modellen steht, zeigt die Seite über [Netzgrenzen](./boundaries).

Wer Software schreibt, die Header liest, sollte beide einplanen.

## Das Ergebnis, das zu alt ist {#the-result-that-is-too-old}

Inzwischen hat das Koordinierungszentrum Jotunheim den Zustand von Svedala aktualisiert. Das ist sein neues SSH-Modell. Der Header sagt ehrlich, welches Modell es ersetzt:

<cim-example src="outdated-input.rq"></cim-example>

Die Zeile ist eine Warnung. Die Topologie ist eine völlig gültige Datei, aber sie wurde aus einem Zustand erstellt, der nicht mehr der aktuelle ist. Die Spannungen wiederum wurden aus dieser Topologie berechnet. Kombiniert man sie mit dem neuen Zustand, passen die Zahlen nicht zusammen, und keine einzelne Datei sieht falsch aus.

Deshalb ist „nimm die neueste Datei jedes Profils“ keine sichere Regel. Besser: beim Ergebnis beginnen, `DependentOn` folgen und dann nach `Supersedes` suchen.

## Gut zu wissen {#good-to-know}

- Ein geändertes Modell bekommt einen neuen Identifikator, nicht nur eine neue Versionsnummer. Sonst können die Verweise das alte Modell nicht vom neuen unterscheiden.
- Eine Datei kann mehr als ein Profil enthalten. Dann hat der Header mehrere Werte für `md:Model.profile`, zum Beispiel Core Equipment und Short Circuit. Eine Abfrage nach dem Profil liefert dann mehrere Zeilen für ein Modell.

*Quellen: IEC 61970-552; ENTSO-E Metadata for Dataset and Distribution Specification, Version 2.4.0; ENTSO-E CGM Building Process Implementation Guide, Version 2.0.*

Weiter: [Ist der Schalter offen?](./switch-state)
