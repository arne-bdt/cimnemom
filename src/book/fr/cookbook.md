---
original: "64d57062825c"
---

# Le livre de recettes SPARQL

De courtes recettes à copier, à modifier et à emporter. Sauf indication contraire, elles s’exécutent ici sur [Svedala](./meet-svedala).

**Avant d’utiliser une recette sur vos propres données :** comparez les noms des graphes. [Cette requête](./profiles) montre ce que vous avez. Si votre serveur garde tout dans le graphe par défaut, supprimez les parties `GRAPH` et `FROM`.

## Que contient ce modèle ? {#what-is-in-this-model}

La première requête à lancer sur un jeu de données inconnu. Repérez les classes que vous n’attendiez pas, et celles qui manquent.

<cim-example src="svedala-classes.rq"></cim-example>

## Tout sur un objet {#everything-about-one-object}

Le résultat indique aussi le graphe : vous voyez ainsi quel profil dit quoi.

<cim-example src="recipe-one-object.rq"></cim-example>

## Qui fait référence à cet objet ? {#who-points-to-this-object}

La même question, prise par l’autre bout. Dans CIM, la moitié de ce que l’on sait d’un objet se trouve dans les autres objets, ceux qui renvoient à lui.

<cim-example src="recipe-who-refers.rq"></cim-example>

## Tous les équipements d’un poste {#all-equipment-of-a-substation}

Un équipement se trouve dans un niveau de tension, ou directement dans le poste, comme souvent les transformateurs. `UNION` rassemble les deux. Si votre modèle contient aussi des cellules, ou travées (`cim:Bay`), ajoutez un troisième motif pour elles.

<cim-example src="recipe-equipment-per-substation.rq"></cim-example>

## Où vont les lignes d’un poste ? {#where-do-the-lines-of-a-substation-go}

Partez des nœuds du poste, suivez chaque ligne, et regardez où elle arrive. Au bout de la ligne d’interconnexion `TieLine_SD-EH2`, il n’y a pas de poste, car elle se termine à un point frontière.

<cim-example src="recipe-line-ends.rq"></cim-example>

## Quelles valeurs manquent ? {#which-values-are-missing}

Ici : les disjoncteurs sans position normale. Changez la classe et la propriété pour chercher d’autres lacunes. Cette recette et la suivante utilisent le modèle cassé de [Que veut dire « valide » ?](./validity)

<cim-example src="recipe-missing-value.rq"></cim-example>

## Quelles références ne mènent nulle part ? {#which-references-lead-nowhere}

Toutes les références à des objets qui n’ont pas de classe dans ce graphe. Si vous cherchez une référence vers un autre profil, ajoutez son graphe avec `FROM`.

<cim-example src="recipe-lost-references.rq"></cim-example>

## Le bilan de chaque nœud est-il nul ? {#does-each-bus-balance}

Ce qui entre doit ressortir. Cette requête ne montre que les nœuds électriques dont le bilan s’écarte de zéro de plus de 1 MW.

<cim-example src="recipe-bus-balance.rq"></cim-example>

Deux nœuds, et le même nombre avec des signes opposés. Les 203 MW passent de l’un à l’autre. Ce qui les relie, c’est le disjoncteur conservé (retained) que vous avez rencontré dans [Parcourir le réseau](./topology#check-the-topology-processor). Or les disjoncteurs ne figurent pas dans la liste des classes de la requête, qui ne compte donc pas leur flux.

## Quelles lignes ont les plus grandes pertes ? {#which-lines-lose-the-most}

Additionnez les flux aux deux extrémités d’une ligne. Ce qui reste s’est perdu en route, sous forme de chaleur.

<cim-example src="recipe-losses.rq"></cim-example>

## D’autres recettes dans les chapitres {#more-recipes-in-the-chapters}

| Question | Page |
|---|---|
| Quels disjoncteurs un poste a-t-il ? | [Trouver les disjoncteurs](./find-the-breakers) |
| Comment trouver toutes les sous-classes d’une classe ? | [Classes et héritage](./classes) |
| Que signifie cette propriété, et quelle est son unité ? | [Chercher dans le dictionnaire](./dictionary) |
| Quel profil est dans quel graphe ? | [Un réseau, plusieurs profils](./profiles) |
| De quels modèles ce résultat a-t-il besoin ? | [L’en-tête du modèle](./model-header) |
| Quels organes de coupure ne sont pas dans leur position normale ? | [L’organe de coupure est-il ouvert ?](./switch-state) |
| Qu’est-ce qui est raccordé à ce nœud ? | [Bornes et nœuds](./terminals) |
| Que puis-je atteindre à partir de ce nœud ? | [Parcourir le réseau](./topology) |
| Quelles limites sont dépassées ? | [Les nombres qui mentent](./numbers) |
| Quels nœuds n’ont pas de tension, et quel est le taux de charge d’une ligne ? | [Lire un résultat de calcul de répartition](./power-flow) |
| Qui a une ligne à la frontière ? | [La frontière entre deux réseaux](./boundaries#does-everybody-show-up) |
| Les voisins concordent-ils ? | [Assembler plusieurs réseaux](./assembly) |
| Que change un modèle de différence ? | [N’envoyer que les modifications](./differences) |

## Quand une requête ne renvoie rien {#when-a-query-returns-nothing}

SPARQL ne vous avertit pas. Parcourez cette liste :

1. Chaque nom de propriété est-il correct ? `cim:Switch.opne` est parfaitement autorisé, mais ne correspond à rien.
2. L’espace de noms est-il correct ? `http://iec.ch/TC57/CIM100#` appartient à CGMES 3.0. Les modèles plus anciens en utilisent un autre.
3. Cherchez-vous dans le bon [graphe](./profiles) ? Une requête sans `GRAPH` ni `FROM` ne voit que le graphe par défaut.
4. Demandez-vous une classe générale, alors que les données indiquent la [sous-classe](./classes) ?
5. Les deux côtés de la jointure ont-ils les mêmes [identifiants](./identity) ?
6. Comparez-vous [un texte avec un nombre](./numbers) ?
7. Une valeur manque-t-elle dans les données, et avez-vous oublié `OPTIONAL` ?

Supprimez les lignes de la requête une à une, jusqu’à ce que le résultat ne soit plus vide. La dernière que vous avez supprimée est la coupable.
