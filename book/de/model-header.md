---
original: "400b735781f3"
---

# Das Etikett lesen: der Modell-Header

In Ihrem Postfach landen sechs Dateien, und sie heißen `final.xml`, `final2.xml` und so ähnlich. Welche gehören zusammen?

Auf Dateinamen ist kein Verlass. Zum Glück beginnt jede CIMXML-Datei mit einem Header, und der ist so etwas wie das Etikett auf einem Marmeladenglas. Was darauf steht, legt IEC 61970-552 fest:

| Eigenschaft | Bedeutung |
|---|---|
| `md:Model.profile` | Das Profil des Inhalts, mit seiner Version |
| `md:Model.scenarioTime` | Der Zeitpunkt, den das Modell beschreibt |
| `md:Model.created` | Der Zeitpunkt, zu dem die Datei geschrieben wurde |
| `md:Model.version` | Eine Nummer für Menschen. Sie steigt, wenn sich der Inhalt ändert. |
| `md:Model.modelingAuthoritySet` | Wer für diesen Teil des Modells verantwortlich ist, also der Modellverantwortliche |
| `md:Model.DependentOn` | Die Modelle, auf denen dieses hier aufbaut |
| `md:Model.Supersedes` | Die Modelle, die dieses hier ersetzt |

Der Identifikator des Headers ist der Identifikator des Modells. Auch er ist eine UUID. `DependentOn` und `Supersedes` verweisen darauf.

Ein Header beschreibt ein Modell und kein Netz. Deshalb hat er hier seinen eigenen Graphen, zum Beispiel `cgmes:header:EQ`.

## Der Kette folgen {#follow-the-chain}

Für sich allein ist das Ergebnis einer Lastflussberechnung nur eine Liste von Spannungen an unbekannten Orten. Es braucht die Topologie, die Topologie braucht den Zustand, und der Zustand braucht die Betriebsmittel. Fangen Sie also beim Ergebnis an und sammeln Sie alles ein:

<cim-example src="follow-dependencies.rq"></cim-example>

Das Pluszeichen in `md:Model.DependentOn+` bedeutet „ein oder mehr Schritte“. So bekommen Sie die vollständige Einkaufsliste, egal wie lang die Kette ist. Jeder Header steht in einem eigenen Graphen, und ein Pfad [kann seinen Graphen nicht verlassen](./profiles#folders-or-one-pile). Deshalb legen die fünf Zeilen mit `FROM` die Header auf einen Stapel, und der Pfad kann von einem Header zum nächsten laufen.

::: tip Zum Ausprobieren
Ändern Sie `"/StateVariables-EU/3.0"` in `"/Topology-EU/3.0"`. Die Liste wird eine Zeile kürzer. Welches Modell fehlt jetzt?
:::

## Zwei Unbekannte in der Liste {#two-strangers-in-the-list}

Zwei Zeilen haben keine Beschreibung, nur einen Identifikator. Fehlt da etwas? Das Betriebsmittelmodell braucht diese beiden Modelle, also suchen wir sie in allen Graphen:

<cim-example src="who-is-missing.rq"></cim-example>

Da sind sie: die beiden Boundary-Modelle. Ihre Namen haben wir nicht gefunden, weil ihre Header eine andere Sprache sprechen. Sie verwenden `dcat:Dataset` und `dcterms:description`, Wörter aus dem allgemeinen Vokabular für Datenkataloge. ENTSO-E beschreibt diese neuere Art von Header in einer eigenen Spezifikation. Eine Zeit lang werden Ihnen noch beide Arten begegnen. Was in diesen beiden Modellen steht, zeigt die Seite über [Netzgrenzen](./boundaries).

Wer Software schreibt, die Header liest, sollte sich auf beide Arten einstellen.

## Das Ergebnis, das zu alt ist {#the-result-that-is-too-old}

Inzwischen hat das Koordinierungszentrum Jotunheim den Zustand von Svedala aktualisiert. Hier ist das neue SSH-Modell. In seinem Header steht ganz ehrlich, welches Modell es ersetzt:

<cim-example src="outdated-input.rq"></cim-example>

Die Zeile ist eine Warnung. Die Topologie ist eine völlig gültige Datei, aber sie wurde aus einem Zustand berechnet, der nicht mehr aktuell ist. Aus dieser Topologie wiederum stammen die Spannungen. Kombiniert man sie mit dem neuen Zustand, passen die Zahlen nicht zusammen, obwohl jede Datei für sich genommen richtig aussieht.

Auf die Regel „Nimm von jedem Profil die neueste Datei“ ist deshalb kein Verlass. Fangen Sie lieber beim Ergebnis an, folgen Sie `DependentOn` und suchen Sie dann nach `Supersedes`. Eine Ausnahme ist die [Boundary](./assembly#the-boundary-is-an-exception): Beim Zusammenführen gilt ihre offizielle Version und nicht die aus dem Header.

## Gut zu wissen {#good-to-know}

- Ein geändertes Modell bekommt einen neuen Identifikator, nicht nur eine neue Versionsnummer. Sonst wüsste man bei einem Verweis nicht, ob er das alte oder das neue Modell meint.
- Eine Datei kann mehr als ein Profil enthalten. Dann hat der Header mehrere Werte für `md:Model.profile`, zum Beispiel Core Equipment und Short Circuit. Eine Abfrage nach dem Profil liefert dann mehrere Zeilen für ein Modell.

*Quellen: IEC 61970-552; ENTSO-E Metadata for Dataset and Distribution Specification, Version 2.4.0; ENTSO-E CGM Building Process Implementation Guide, Version 2.0.*

Weiter: [Ist der Schalter offen?](./switch-state)
