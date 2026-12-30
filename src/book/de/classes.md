---
original: "5cb89cd83bd0"
---

# Der Schalter, den es nicht gibt

Svedala hat Leistungsschalter (Breaker) und Trennschalter (Disconnector). Beides sind Schalter (Switch). Fragen wir also nach allen Schaltern:

<cim-example src="switch-exact.rq"></cim-example>

Null Zeilen. Die Abfrage ist richtig, und die Daten sind es auch. Was ist da los?

## Ein Leistungsschalter sagt nicht, dass er ein Schalter ist {#a-breaker-does-not-say-that-it-is-a-switch}

In CIM ist ein Leistungsschalter ein spezieller „ProtectedSwitch“ (ein Schalter mit Schutz), und der ist wiederum ein spezieller Schalter. Hier ist ein Ausschnitt aus dem Klassenbaum:

```
IdentifiedObject
└─ PowerSystemResource
   └─ Equipment
      └─ ConductingEquipment
         └─ Switch
            ├─ Disconnector
            ├─ GroundDisconnector
            ├─ Fuse
            └─ ProtectedSwitch
               ├─ LoadBreakSwitch
               └─ Breaker
                  └─ DisconnectingCircuitBreaker
```

In den Daten steht aber nur `a cim:Breaker`. Jedes Objekt nennt seine speziellste Klasse und sonst nichts. Den Rest ergänzen wir im Kopf. SPARQL tut das nicht, es findet nur die Triples, die wirklich da sind.

## Der schnelle Weg: nach einer Eigenschaft fragen {#the-quick-way-ask-for-a-property}

Für eine erste Antwort brauchen Sie den Baum nicht. Alles, was eine Normalstellung hat, ist ein Schalter. Fragen Sie also nach dieser Eigenschaft und lassen Sie die Klasse offen:

<cim-example src="switch-by-property.rq"></cim-example>

Da sind sie: 1.470 Schalter. Eigenschaften werden vererbt, aber sie behalten den Namen der Klasse, die sie definiert hat. Ein Leistungsschalter hat also `cim:Switch.open` und `cim:Equipment.inService`. Ein `cim:Breaker.open` gibt es nicht. Wer es trotzdem schreibt, bekommt ein leeres Ergebnis und keine Fehlermeldung.

Dieser Trick klappt nur, wenn jeder Schalter den Wert wirklich hat. Ein Schalter, bei dem er fehlt, taucht gar nicht erst auf. Für eine Prüfung brauchen Sie deshalb den Baum.

## Den Baum dazuholen {#bring-the-tree}

Auch der Baum selbst ist RDF. Er steht im Wörterbuch jedes Profils, hier also im Graphen `cgmes:schema:EQ`. Darin können Sie vom Leistungsschalter bis ganz nach oben klettern:

<cim-example src="class-tree.rq"></cim-example>

Nun kombinieren wir beide Graphen. Das erste Muster findet alle Arten von Schaltern, das zweite findet die Objekte dazu:

<cim-example src="switch-subclasses.rq"></cim-example>

Es kommen dieselben Zahlen heraus. Der Stern in `rdfs:subClassOf*` bedeutet „null oder mehr Schritte“. Die Null ist wichtig: Ohne sie würden Objekte fehlen, die direkt ein `cim:Switch` sind.

Manche Server nehmen Ihnen das Klettern ab. Das nennt man Inferenz oder Reasoning. Dann funktioniert auch die erste Abfrage. Finden Sie heraus, zu welcher Sorte Ihr Server gehört, denn je nach Server liefert dieselbe Abfrage verschiedene Antworten.

::: tip Zum Ausprobieren
Ersetzen Sie in der letzten Abfrage `cim:Switch` durch `cim:ConductingEquipment`. Wie viele Arten von Betriebsmitteln können in Svedala Strom leiten? Verwenden Sie danach `cim:Breaker` und machen Sie aus dem Stern ein Pluszeichen (ein oder mehr Schritte). Wer verschwindet?
:::

*Quelle: der Klassenbaum der Vokabulare von CGMES 3.0.*

Weiter: [Im Wörterbuch nachschlagen](./dictionary)
