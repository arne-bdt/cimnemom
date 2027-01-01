---
original: "4ab36823e33f"
---

# Les nombres qui mentent

Lequel est le plus grand, 20 ou 110 ? Posez la question à un ordinateur qui les prend pour du texte :

<cim-example src="text-or-number.rq"></cim-example>

Ce sont les tensions normalisées du réseau. La requête les trie comme des mots : « 110 » passe donc avant « 20 », comme dans un dictionnaire.

## D’où vient ce texte {#where-the-text-comes-from}

Un fichier CIMXML contient `<cim:BaseVoltage.nominalVoltage>110</…>`, et rien n’y indique qu’il s’agit d’un nombre. Le type se trouve dans le [dictionnaire](./dictionary) du profil : c’est une tension, dont la valeur est un nombre à virgule flottante. Un outil qui connaît CGMES va l’y chercher. Un outil RDF généraliste ne le fait pas, et pour lui, toute valeur est du texte. C’est ce que montre cet exemple, le seul du livre dont les données sont chargées sans les types.

::: tip À vous de jouer
Ajoutez `FILTER (?text > 100)` avant la dernière accolade. Toutes les lignes disparaissent, sans le moindre message d’erreur : un texte et un nombre ne se comparent pas. Remplacez ce filtre par `FILTER (xsd:float(?text) > 100)`.
:::

Au passage, si vous croisez `3.8E2` dans un outil ou un fichier, pas d’inquiétude : c’est 380 en tenue de soirée.

## Le signe indique un sens {#the-sign-is-a-direction}

`cim:SvPowerFlow.p` est positif quand la puissance quitte le nœud et entre dans l’équipement. La même convention vaut pour les charges et les machines. La charge de Hammarvattnet soutire 0,75 MW et a `p = 0.749655`. Son alternateur produit 4,2 MW et a `p = -4.20678`. Autrement dit, la valeur répond à la question : « Combien cet équipement prend-il au nœud ? »

Vous pouvez donc additionner les flux de tout ce qui est raccordé à un même nœud électrique, et la somme est nulle. Ou presque.

## Ne testez jamais l’égalité de nombres flottants {#never-ask-floats-for-equality}

Un nombre à virgule flottante est arrondi, puis il l’est une nouvelle fois à l’écriture du fichier. Une somme qui devrait être nulle vaut souvent `0.0004`. Prévoyez donc une tolérance : écrivez `ABS(?sum) < 0.01` et non `?sum = 0`. Fixez cette tolérance avec les personnes qui utilisent le résultat.

Deux outils peuvent aussi donner deux sommes différentes, parce que l’un additionne avec plus de chiffres. Pour les pertes de Svedala, un outil dit 207,553062 MW et un autre 207,55316 MW. En salle de contrôle, personne ne verra la différence. S’il vous faut vraiment les mêmes chiffres partout, écrivez `SUM(xsd:decimal(STR(?p)))`. Chaque nombre est alors pris exactement comme il est écrit, et le calcul se fait en nombres décimaux.

Peut-on voir ces arrondis à l’œuvre ? Dans CGMES 3.0, une limite a deux valeurs : `cim:CurrentLimit.normalValue` dans EQ et `cim:CurrentLimit.value` dans SSH. Par forte chaleur, la seconde peut être plus basse. Où diffèrent-elles à Svedala ?

<cim-example src="limit-values.rq"></cim-example>

La chaleur n’y est pour rien : seul le dernier chiffre change. On dirait que quelqu’un a arrondi deux fois, et pas de la même façon.

## La ligne est-elle en surcharge ? {#is-the-line-overloaded}

La limite est en ampères, mais les résultats ne contiennent aucune intensité : SV donne la puissance et la tension. Heureusement, en triphasé, S = √3 · U · I. Et comme le SPARQL standard n’a pas de racine carrée, nous comparons les carrés :

<cim-example src="line-limits.rq"></cim-example>

Que de lignes en surcharge ! Avant d’appeler la salle de contrôle, regardez les chiffres de plus près. Les noms des limites commencent par `tatl` ou `patl`. La PATL est l’intensité que la ligne supporte en permanence, et la TATL est une limite pour une courte durée, ici 600 secondes. Presque tous les dépassements concernent une TATL d’exactement 500 A.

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

La ligne supporterait 3 600 A en permanence, mais seulement 500 A pendant dix minutes ? C’est absurde : pour une courte durée, on admet une intensité *plus élevée*. Quelqu’un a-t-il interverti les deux valeurs ? Non : chaque limite d’intensité de courte durée de Svedala vaut exactement 500 A, en 11 kV comme en 400 kV. Les 500 A ont donc tout l’air d’une valeur de remplissage dans les données de test, et la ligne se porte bien.

Une seule ligne dépasse bel et bien sa limite permanente : CL5, limitée à 600 A.

*Source : unités, signes et valeurs des limites d’après les vocabulaires CGMES 3.0 (IEC 61970-600-2).*

Suite : [Transformateurs et réglage de la tension](./transformers)
