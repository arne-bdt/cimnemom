---
original: "80d92629c972"
---

# Parcourir le réseau

Vous connaissez [les bornes et les nœuds](./terminals). Aller d’un nœud au suivant demande quatre sauts : revenir à la borne, passer à l’équipement, revenir à son autre borne, passer au nœud suivant. Le `^` signifie « à contresens de la flèche ».

Voici un pas à partir du jeu de barres principal de Storfors :

<cim-example src="one-step.rq"></cim-example>

<StorforsDiagram />

Mettez maintenant une étoile derrière ce pas, et marchez aussi loin que possible. Nous partons de l’alternateur :

<cim-example src="walk-the-grid.rq"></cim-example>

Un seul chemin de propriétés, et nous atteignons les 13 nœuds du poste. Cela fonctionne dans un seul graphe, car les bornes, les équipements et les nœuds sont tous dans EQ. Un chemin [ne peut pas quitter son graphe](./profiles#folders-or-one-pile).

Trop beau pour être vrai ? Oui. `AT131_C130_STORF` est dans la liste, le jeu de barres qui est [séparé du reste](./switch-state). Nous avons traversé sans hésiter des organes de coupure ouverts. Un chemin de propriétés ne regarde que les flèches. Il ne peut pas s’arrêter en route pour demander une position.

::: warning Un seul poste
Cet exemple utilise un fichier qui ne contient que le poste Storfors. Sur Svedala tout entier, le parcours visite 1 192 nœuds, et le petit moteur de cette page n’y arrive pas dans le temps imparti.
:::

## Des nœuds de connectivité aux nœuds électriques {#from-nodes-to-buses}

L’outil qui en est capable fait le traitement de topologie (topology processing). Il prend les nœuds de connectivité d’EQ et les positions des organes de coupure de SSH, et il colle ensemble les nœuds qu’un organe de coupure fermé relie. Chaque paquet est un `cim:TopologicalNode`. Dans un calcul, on parle de nœud électrique, ou « bus » en anglais. Le résultat est le profil TP. (Certains modèles fonctionnent autrement. Ils viennent à la fin de cette page.)

<cim-example src="nodes-and-buses.rq"></cim-example>

Cette requête ne regarde que le niveau 135 kV. Ses douze nœuds de connectivité sont devenus deux nœuds électriques. Le premier est à 143,3 kV. Le second est le jeu de barres C130, tout seul et sans tension.

EQ ne change pas quand quelqu’un manœuvre un organe de coupure. TP, si. Ne réutilisez jamais la topologie de 10 h 30 pour l’état de 11 h 30.

## Contrôler le traitement de topologie {#check-the-topology-processor}

Nous pouvons vérifier son travail. Les deux côtés d’un organe de coupure fermé doivent être sur le même nœud électrique. Les deux côtés d’un organe de coupure ouvert sont en général sur des nœuds différents.

<cim-example src="switch-between-buses.rq"></cim-example>

Parfait : là où `?open` est vrai, `?sameBus` est faux, et inversement.

Et dans le reste du réseau ? Cherchons les organes de coupure fermés entre deux nœuds électriques différents. Il ne devrait pas y en avoir.

<cim-example src="switch-contradictions.rq"></cim-example>

Quarante-sept ! La topologie de Svedala est-elle fausse ? Regardez la deuxième colonne. Tous sauf un sont *hors service*. Un calcul doit ignorer un tel organe de coupure, qui ne relie donc rien. Le traitement de topologie avait raison, et notre règle était trop simple.

Il reste un suspect : `FT41_SVC-S(1)`. Il est en service et fermé, et il a quand même deux nœuds électriques. La réponse est une propriété de plus.

::: tip À vous de jouer
Ajoutez `cim:Switch.retained ?retained ;` après `?s cim:Switch.normalOpen ?normal ;`, et ajoutez `?retained` à la ligne `SELECT`. Un seul organe de coupure dit `true`. Devinez lequel.
:::

Un organe de coupure **conservé** (retained) reste visible dans le calcul. Il a donc deux nœuds électriques, même quand il est fermé. Affaire classée. Un contrôle qui trouve quelque chose n’a pas toujours raison. Mais il vous apprend toujours quelque chose sur les données, ou sur le contrôle.

## Deux sortes de modèles {#two-kinds-of-model}

Les modèles avec des nœuds de connectivité et des organes de coupure sont en topologie détaillée (node-breaker). Certains modèles n’ont pas de nœuds de connectivité, et contiennent tout au plus les organes de coupure conservés : les bornes mènent directement aux nœuds électriques. Ils sont en topologie nodale (bus-branch). Ici, TP n’est pas un résultat : personne ne peut le calculer, il faut donc que quelqu’un le conserve, tout comme EQ. Vous pouvez calculer un modèle en topologie nodale à partir d’un modèle en topologie détaillée. Le chemin inverse est impossible, car les organes de coupure ont disparu.

*Sources : les descriptions des vocabulaires CGMES 3.0 ; ENTSO-E Quality of CGMES Datasets and Calculations, version 4.1.4, pour les règles sur les organes de coupure et les nœuds électriques.*

Suite : [Les nombres qui mentent](./numbers)
