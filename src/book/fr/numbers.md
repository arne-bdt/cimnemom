---
original: "78f89f1f7d92"
---

# Les nombres qui mentent

Lequel est le plus grand, 20 ou 110 ? Demandez à un ordinateur qui les prend tous les deux pour du texte :

<cim-example src="text-or-number.rq"></cim-example>

Ce sont les tensions normalisées du réseau. La requête trie selon le texte, et « 110 » vient avant « 20 », comme dans un dictionnaire.

## D’où vient ce texte {#where-the-text-comes-from}

CIMXML écrit `<cim:BaseVoltage.nominalVoltage>110</…>`. Il ne dit pas que c’est un nombre. Le type se trouve dans le [dictionnaire](./dictionary) du profil, et là, c’est une tension avec une valeur en virgule flottante. Un outil qui connaît CGMES va l’y chercher. Un outil RDF général ne le fait pas, et chaque valeur devient du texte. Nous avons chargé sans les types les données de ce seul exemple.

::: tip À vous de jouer
Ajoutez `FILTER (?text > 100)` avant la dernière accolade. Toutes les lignes disparaissent, sans erreur, car on ne peut pas comparer un texte et un nombre. Remplacez-le par `FILTER (xsd:float(?text) > 100)`.
:::

Au passage, certains outils et certains fichiers écrivent `3.8E2` pour ce nombre. C’est simplement 380 en tenue de soirée.

## Le signe indique un sens {#the-sign-is-a-direction}

`cim:SvPowerFlow.p` est positif quand la puissance quitte le nœud et entre dans l’équipement. La même convention vaut pour les charges et les machines. La charge de Hammarvattnet soutire 0,75 MW et a `p = 0.749655`. Son alternateur produit 4,2 MW et a `p = -4.20678`. Lisez : « combien cette chose prend-elle au nœud ? »

Vous pouvez donc additionner les flux de tout ce qui est raccordé à un même nœud électrique, et la somme est nulle. Ou presque.

## Ne testez jamais l’égalité de nombres flottants {#never-ask-floats-for-equality}

Les nombres à virgule flottante sont arrondis, et ils le sont encore une fois quand quelqu’un écrit le fichier. Une somme qui doit être nulle vaut souvent `0.0004`. Comparez avec une tolérance : écrivez `ABS(?sum) < 0.01` et non `?sum = 0`. Fixez cette tolérance avec les personnes qui utilisent le résultat.

Deux outils peuvent aussi donner deux sommes différentes, parce que l’un additionne avec plus de chiffres. Pour les pertes de Svedala, un outil dit 207,553062 MW et un autre 207,55316 MW. Personne ne le remarque en salle de contrôle. S’il vous faut vraiment les mêmes chiffres partout, écrivez `SUM(xsd:decimal(STR(?p)))`. Chaque nombre est alors pris exactement comme il est écrit, et le calcul se fait en nombres décimaux.

Peut-on voir cet effet ? Dans CGMES 3.0, une limite a deux valeurs : `cim:CurrentLimit.normalValue` dans EQ et `cim:CurrentLimit.value` dans SSH. Par une journée chaude, la seconde peut être plus basse. Où sont-elles différentes dans Svedala ?

<cim-example src="limit-values.rq"></cim-example>

Ce n’est pas une journée chaude. Les différences portent sur le dernier chiffre. On dirait que quelqu’un a arrondi deux fois, et de deux façons différentes.

## La ligne est-elle en surcharge ? {#is-the-line-overloaded}

Une limite en ampères n’a pas d’équivalent direct dans les résultats. SV contient la puissance et la tension. En triphasé, S = √3 · U · I. Le SPARQL standard n’a pas de racine carrée, nous comparons donc les carrés :

<cim-example src="line-limits.rq"></cim-example>

Que de lignes en surcharge ! Avant d’appeler la salle de contrôle, regardez les chiffres. Les noms commencent par `tatl` ou `patl`. La PATL est l’intensité que la ligne supporte en permanence, et la TATL est une limite pour une courte durée, ici 600 secondes. Presque tous les dépassements concernent une TATL d’exactement 500 A.

::: tip À vous de jouer
Est-ce vraisemblable ? Prenez la ligne CL13. Remplacez tout ce qui suit `WHERE` par ceci :

```sparql
{
  GRAPH cgmes:model:EQ {
    ?l cim:OperationalLimit.OperationalLimitSet/cim:OperationalLimitSet.Terminal
        /cim:Terminal.ConductingEquipment/cim:IdentifiedObject.name ?name ;
      cim:IdentifiedObject.name ?limit .
    FILTER (?name = "CL13")
  }
  GRAPH cgmes:model:SSH { ?l cim:CurrentLimit.value ?ampere }
}
```
:::

La ligne supporterait 3 600 A pour toujours, mais seulement 500 A pendant dix minutes ? C’est impossible, car une courte durée autorise une intensité *plus élevée*. Quelqu’un a-t-il interverti les deux valeurs ? Non : chaque limite d’intensité de courte durée de Svedala vaut exactement 500 A, en 11 kV comme en 400 kV. Les 500 A ont donc tout l’air d’une valeur de remplissage dans les données de test, et la ligne va bien.

Il reste une ligne qui dépasse sa limite permanente : CL5. Là, la limite est de 600 A.

*Source : unités, signes et valeurs des limites d’après les vocabulaires CGMES 3.0 (IEC 61970-600-2).*

Suite : [Transformateurs et réglage de la tension](./transformers)
