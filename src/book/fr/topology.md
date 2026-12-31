---
original: "cf50081307d3"
---

# Parcourir le réseau

Vous connaissez [les bornes et les nœuds](./terminals). Pour aller d’un nœud au suivant, il faut quatre sauts : revenir à la borne, passer à l’équipement, revenir à son autre borne, passer au nœud suivant. Le `^` signifie « à contresens de la flèche ».

Voici un premier pas, au départ de A130, le jeu de barres principal de [Storfors](./switch-state) :

<cim-example src="one-step.rq"></cim-example>

Ajoutez maintenant une étoile après ce pas, et marchez aussi loin que possible. Nous partons de l’alternateur :

<cim-example src="walk-the-grid.rq"></cim-example>

Avec un seul chemin de propriétés, nous atteignons les 13 nœuds du poste. Et nous n’avons besoin que d’un graphe, car les bornes, les équipements et les nœuds sont tous dans EQ. Un chemin [ne peut pas quitter son graphe](./profiles#folders-or-one-pile).

Trop beau pour être vrai ? Eh oui. La liste contient `AT131_C130_STORF`, le jeu de barres qui est pourtant [séparé du reste](./switch-state). Nous avons traversé des organes de coupure ouverts sans même nous en rendre compte. Un chemin de propriétés ne regarde que les flèches. Il ne peut pas s’arrêter en route pour demander une position.

::: warning Un seul poste
Cet exemple utilise un fichier qui ne contient que le poste Storfors. Pour Svedala tout entier, le parcours passe par 1 192 nœuds, et le petit moteur de cette page n’arrive pas au bout dans le temps imparti.
:::

## Des nœuds de connectivité aux nœuds électriques {#from-nodes-to-buses}

Pour tenir compte des positions, il faut un autre outil : un programme de traitement de topologie (topology processor). Il prend les nœuds de connectivité dans EQ et les positions des organes de coupure dans SSH. Quand un organe de coupure est fermé, les nœuds situés de part et d’autre n’en font plus qu’un. Le résultat est un `cim:TopologicalNode`, un nœud topologique. Dans la pratique, on dit plutôt **nœud électrique**, ou « bus » en anglais, et ce livre fait de même. Tous ces nœuds forment le profil TP. (Certains modèles fonctionnent autrement. Nous y viendrons à la fin de cette page.)

<cim-example src="nodes-and-buses.rq"></cim-example>

Cette requête ne regarde que le niveau 135 kV. Ses douze nœuds de connectivité ne forment plus que deux nœuds électriques. Le premier est à 143,3 kV. Le second, c’est le jeu de barres C130, tout seul et sans tension.

<BusFinder />

EQ ne change pas quand quelqu’un manœuvre un organe de coupure. TP, si. Ne réutilisez jamais la topologie de 10 h 30 pour l’état de 11 h 30.

## Contrôler le traitement de topologie {#check-the-topology-processor}

Ce travail peut se vérifier. Les deux côtés d’un organe de coupure fermé doivent être sur le même nœud électrique. Les deux côtés d’un organe de coupure ouvert sont en général sur des nœuds différents.

<cim-example src="switch-between-buses.rq"></cim-example>

Parfait : là où `?open` est vrai, `?sameBus` est faux, et inversement.

Et dans le reste du réseau ? Cherchons les organes de coupure fermés entre deux nœuds électriques différents. Il ne devrait pas y en avoir.

<cim-example src="switch-contradictions.rq"></cim-example>

Quarante-sept ! La topologie de Svedala est-elle fausse ? Regardez la deuxième colonne. Tous sauf un sont *hors service*. Un calcul doit ignorer ces organes de coupure, qui ne relient donc rien. Le traitement de topologie avait raison, et notre règle était trop simple.

Il reste un suspect : `FT41_SVC-S(1)`. Il est en service et fermé, et pourtant il sépare deux nœuds électriques. Pour comprendre, il nous faut une propriété de plus.

::: tip À vous de jouer
Ajoutez `cim:Switch.retained ?retained ;` après `?s cim:Switch.normalOpen ?normal ;`, et ajoutez `?retained` à la ligne `SELECT`. Un seul organe de coupure répond `true`. Devinez lequel.
:::

Un organe de coupure **conservé** (retained) reste visible dans le calcul. Il sépare donc deux nœuds électriques, même quand il est fermé. Affaire classée. Un contrôle qui sonne l’alarme n’a pas toujours raison, mais il vous apprend toujours quelque chose, sur les données ou sur lui-même.

## Deux sortes de modèles {#two-kinds-of-model}

Les modèles avec des nœuds de connectivité et des organes de coupure sont en topologie détaillée (node-breaker). D’autres n’ont pas de nœuds de connectivité, et contiennent tout au plus les organes de coupure conservés : les bornes y mènent directement aux nœuds électriques. Ces modèles sont en topologie nodale (bus-branch). Dans ce cas, TP n’est pas un résultat. Personne ne peut le calculer : quelqu’un doit donc le tenir à jour, tout comme EQ. À partir d’une topologie détaillée, vous pouvez calculer une topologie nodale. L’inverse est impossible, car les organes de coupure ont disparu.

*Sources : les descriptions des vocabulaires CGMES 3.0 ; ENTSO-E Quality of CGMES Datasets and Calculations, version 4.1.4, pour les règles sur les organes de coupure et les nœuds électriques.*

Suite : [Les nombres qui mentent](./numbers)
