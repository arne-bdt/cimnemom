---
original: "fb6bcf699f8d"
---

# Un réseau, plusieurs profils

Vous avez rencontré les profils dans [l’introduction](./exchange) : EQ est ce que nous avons construit, SSH ce que nous supposons, TP ce qui forme électriquement un seul point, et SV ce que le calcul a trouvé. Chacun a son propre graphe. Voici tous les graphes de Svedala et de ses dictionnaires, avec le nombre d’objets dans chacun :

<cim-example src="list-graphs.rq"></cim-example>

La première partie d’un nom dit à quoi servent les données, et la deuxième est le profil. `cgmes:model:EQ` est un réseau. `cgmes:common:EQ` contient des [objets que tous les réseaux partagent](./boundaries#a-model-with-holes), comme les tensions normalisées. `cgmes:boundary:EQ` est la [frontière entre deux réseaux](./boundaries).

## Une jointure entre profils {#join-across-profiles}

Quelle puissance la charge de Hammarvattnet soutire-t-elle, et sous quelle tension ? Le nom est dans EQ, la charge dans SSH, le nœud électrique dans TP et la tension dans SV. Aucun fichier ne peut répondre seul.

<cim-example src="join-profiles.rq"></cim-example>

Ce sont les variables qui font le travail. `?consumer` est dans EQ et SSH, `?terminal` est dans EQ et TP, et `?b` est dans TP et SV. Cela fonctionne parce que tous les profils utilisent les mêmes identifiants.

::: tip À vous de jouer
Déplacez la ligne avec `cim:EnergyConsumer.p` du graphe SSH vers les accolades du graphe EQ. Zéro ligne. La propriété existe bien, mais elle est dans le mauvais dossier. Quand une requête ne renvoie rien, vérifiez toujours le profil.
:::

## Ou tout verser dans le même saladier {#or-pour-everything-into-one-bowl}

Si l’origine n’a pas d’importance, `FROM` réunit des graphes pour une requête. Voici les plus grandes charges de Svedala :

<cim-example src="merge-graphs.rq"></cim-example>

C’est plus court, et un chemin peut maintenant traverser tous les profils. Le prix à payer : vous ne voyez plus quel profil a dit quoi.

## Des dossiers ou une seule pile ? {#folders-or-one-pile}

`GRAPH` et `FROM` se ressemblent, mais ils déterminent ce qu’un chemin peut faire. Pensez à des dossiers sur un bureau :

```
GRAPH : regarder dans un seul dossier
┌── EQ ──┐ ┌── TP ──┐ ┌── SV ───┐
│ charge │ │ nœud   │ │ tension │
└────────┘ └────────┘ └─────────┘
Un chemin ne peut pas quitter son dossier.

FROM : mettre les pages sur une seule pile
┌─ EQ + TP + SV ────────────────┐
│ charge ──► nœud ──► tension   │
└───────────────────────────────┘
Un chemin peut tout traverser.
```

- **`GRAPH`** ouvre un seul dossier. Tout ce qui est entre ses accolades doit se trouver dans ce dossier, y compris chaque étape d’un chemin. Pour continuer dans un autre dossier, il vous faut un deuxième `GRAPH` et une variable qui figure dans les deux.
- **`FROM`** sort les pages des dossiers nommés et les met sur une seule pile. Cette pile est le **graphe par défaut** (default graph) de la requête. C’est ce que voit un motif quand il n’est pas entouré d’un `GRAPH`.

Les deux ne se mélangent pas. Avec `FROM`, il n’y a plus de dossiers sur le bureau, et un `GRAPH` dans la même requête ne trouve donc rien. S’il vous faut les deux, nommez à nouveau les dossiers avec `FROM NAMED`.

Si un chemin ne trouve rien, demandez-vous d’abord : toutes ses étapes se trouvent-elles dans le même dossier ?

::: tip À vous de jouer
Supprimez les quatre lignes avec `FROM`. Sans `GRAPH` et sans `FROM`, une requête ne voit que le graphe par défaut, et dans ce livre il est vide. Certains serveurs montrent à la place l’union de tous les graphes. C’est un réglage, et il explique bien des « chez moi, ça marche ».
:::

## Deux profils, un objet {#two-profiles-one-object}

Un objet peut figurer dans plusieurs graphes. Voici ce qu’ils disent d’un disjoncteur de Storfors :

<cim-example src="shared-objects.rq"></cim-example>

EQ et SSH disent tous deux que c’est un `cim:Breaker`. EQ connaît le nom et la position normale, et SSH connaît la position actuelle. Quand vous réunissez les graphes, la déclaration répétée ne compte plus que pour une. RDF ne compte pas combien de fois on dit la même chose.

## Qui crée, et qui ne fait que décrire ? {#who-creates-and-who-only-describes}

Vous voulez modifier le disjoncteur, ou simplement compter tous les disjoncteurs. Auquel des deux graphes vous adressez-vous ? Ce serait bien si les données vous disaient que le disjoncteur naît dans EQ, et que SSH ne fait qu’y ajouter quelque chose.

Les dictionnaires le savent. Une classe qui peut avoir des objets porte la marque `uml:concrete`. Si le profil ne fait qu’ajouter des faits à des objets venus d’ailleurs, la classe porte aussi le mot `Description` :

<cim-example src="who-creates.rq"></cim-example>

EQ crée des disjoncteurs, et SSH les décrit. Un nœud de connectivité vient d’EQ, ou d’un modèle de frontière, qui a son propre dictionnaire EQBD. TP dit ensuite à quel nœud électrique il appartient. Le nœud électrique lui-même, le nœud topologique, est une création de TP.

C’est une astuce très utile pour les programmes. Une propriété comme `cim:IdentifiedObject.name` figure dans de nombreux profils. Un formulaire qui la montre une fois pour chaque profil déroute tout le monde. Adressez-vous au profil qui crée l’objet, et vous obtenez un objet avec un seul nom. C’est exactement ce que fait notre [interface web](https://github.com/arne-bdt/cimnemom).

Reliez maintenant les dictionnaires aux données. Combien d’objets chaque graphe de Svedala crée-t-il ?

<cim-example src="created-objects.rq"></cim-example>

Regardez SSH. Il décrit des milliers d’objets, comme prévu. Mais il semble aussi créer 279 objets. Que peut bien créer une hypothèse sur le réseau ?

<cim-example src="hidden-equipment.rq"></cim-example>

Rien. Ce sont des lignes, des jeux de barres et des transformateurs d’EQ. SSH veut dire s’ils sont en service, mais son dictionnaire n’a pas de classe pour eux. Il utilise donc la classe générale `cim:Equipment`, et le dictionnaire publié ne marque pas cette classe comme une description.

Vous pouvez réparer la règle avec un peu de logique : un profil qui ne fait que décrire des disjoncteurs ne peut pas créer des équipements en général, car un disjoncteur *est* un équipement. Si une sous-classe porte la marque, considérez que la classe la porte aussi. Dans tous les profils de CGMES 3.0, cela ne change que cette seule classe.

::: tip À vous de jouer
Dans la première requête de cette section, remplacez `cim:Breaker` par `cim:PowerTransformer`. Où est SSH ? Vous savez maintenant pourquoi il avait besoin de `cim:Equipment`.
:::

*Sources : IEC 61970-600-2 pour les profils ; les vocabulaires CGMES 3.0.*

Suite : [Lire l’étiquette : l’en-tête du modèle](./model-header)
