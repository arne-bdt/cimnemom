---
original: "8fbbfbd5115b"
---

# Un réseau, plusieurs profils

Vous avez déjà croisé les profils dans [l’introduction](./exchange) : EQ, c’est ce que nous avons construit ; SSH, ce que nous supposons ; TP, ce qui forme électriquement un seul point ; et SV, ce que le calcul a trouvé. Chacun a son propre graphe. Voici tous les graphes de Svedala et de ses dictionnaires, avec le nombre d’objets que contient chacun :

<cim-example src="list-graphs.rq"></cim-example>

La première partie du nom dit à quoi servent les données, et la deuxième indique le profil. `cgmes:model:EQ` est un réseau. `cgmes:common:EQ` contient des [objets que tous les réseaux partagent](./boundaries#a-model-with-holes), comme les tensions normalisées. `cgmes:boundary:EQ` est la [frontière entre deux réseaux](./boundaries).

## Une jointure entre profils {#join-across-profiles}

Quelle puissance la charge de Hammarvattnet soutire-t-elle, et sous quelle tension ? Le nom est dans EQ, la charge dans SSH, le nœud électrique dans TP et la tension dans SV. Aucun fichier ne peut répondre à lui seul.

<cim-example src="join-profiles.rq"></cim-example>

Ce sont les variables qui font le travail. `?consumer` est dans EQ et SSH, `?terminal` est dans EQ et TP, et `?b` est dans TP et SV. Cela fonctionne parce que tous les profils utilisent les mêmes identifiants.

::: tip À vous de jouer
Déplacez la ligne qui contient `cim:EnergyConsumer.p` du graphe SSH vers les accolades du graphe EQ. Zéro ligne. La propriété existe bien, mais vous la cherchez dans le mauvais dossier. Quand une requête ne renvoie rien, vérifiez toujours le profil.
:::

## Ou tout mettre dans le même panier {#or-pour-everything-into-one-bowl}

Quand l’origine des données importe peu, `FROM` réunit plusieurs graphes le temps d’une requête. Voici les plus grandes charges de Svedala :

<cim-example src="merge-graphs.rq"></cim-example>

C’est plus court, et un chemin peut maintenant traverser tous les profils. Le prix à payer : vous ne voyez plus quel profil a dit quoi.

## Des dossiers ou une seule pile ? {#folders-or-one-pile}

`GRAPH` et `FROM` se ressemblent, mais ils ne laissent pas la même liberté à un chemin. Imaginez des dossiers sur un bureau :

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
- **`FROM`** sort les pages des dossiers nommés et les met sur une seule pile. Cette pile est le **graphe par défaut** (default graph) de la requête. C’est là que cherche un motif qui n’est pas entouré d’un `GRAPH`.

Les deux font mauvais ménage. Avec `FROM`, il n’y a plus de dossiers sur le bureau, et un `GRAPH` dans la même requête ne trouve donc rien. S’il vous faut les deux, remettez les dossiers sur le bureau avec `FROM NAMED`.

Si un chemin ne trouve rien, demandez-vous d’abord si toutes ses étapes se trouvent dans le même dossier.

::: tip À vous de jouer
Supprimez les quatre lignes `FROM`. Sans `GRAPH` et sans `FROM`, une requête ne voit que le graphe par défaut, et dans ce livre il est vide. Certains serveurs montrent à la place l’union de tous les graphes. C’est un réglage, et il explique bien des « chez moi, ça marche ».
:::

## Deux profils, un objet {#two-profiles-one-object}

Un objet peut figurer dans plusieurs graphes. Voici ce qu’ils disent d’un disjoncteur de Storfors :

<cim-example src="shared-objects.rq"></cim-example>

EQ et SSH disent tous deux que c’est un `cim:Breaker`. EQ connaît le nom et la position normale, et SSH connaît la position actuelle. Quand vous réunissez les graphes, le triplet en double n’en fait plus qu’un. On peut répéter la même chose autant de fois que l’on veut, RDF ne compte pas.

## Qui crée, et qui ne fait que décrire ? {#who-creates-and-who-only-describes}

Vous voulez modifier le disjoncteur, ou simplement compter tous les disjoncteurs. Auquel des deux graphes devez-vous vous adresser ? L’idéal serait que les données vous le disent : le disjoncteur naît dans EQ, et SSH ne fait que le compléter.

Les dictionnaires, eux, le savent. Une classe qui peut avoir des objets porte la marque `uml:concrete`. Si le profil ne fait qu’ajouter des faits à des objets venus d’ailleurs, la classe porte aussi le mot `Description` :

<cim-example src="who-creates.rq"></cim-example>

EQ crée des disjoncteurs, et SSH les décrit. Un nœud de connectivité vient d’EQ, ou d’un modèle de frontière, qui a son propre dictionnaire, EQBD. TP dit ensuite à quel nœud électrique il appartient. Quant au nœud électrique lui-même, c’est TP qui le crée.

Cette astuce rend de grands services aux programmes. Une propriété comme `cim:IdentifiedObject.name` figure dans de nombreux profils. Un formulaire qui l’affiche une fois par profil déroute tout le monde. Adressez-vous au profil qui crée l’objet, et vous obtenez un seul objet avec un seul nom. C’est exactement ce que fait notre [interface web](https://github.com/arne-bdt/cimnemom/tree/main/backup).

Reliez maintenant les dictionnaires aux données. Combien d’objets chaque graphe de Svedala crée-t-il ?

<cim-example src="created-objects.rq"></cim-example>

Regardez SSH. Il décrit des milliers d’objets, comme prévu. Mais il semble aussi en créer 279. Que peut bien créer une hypothèse sur le réseau ?

<cim-example src="hidden-equipment.rq"></cim-example>

Rien. Ce sont des lignes, des jeux de barres et des transformateurs d’EQ. SSH doit indiquer s’ils sont en service, mais son dictionnaire n’a pas de classe pour eux. Il se rabat donc sur la classe générale `cim:Equipment`, et le dictionnaire publié ne marque pas cette classe comme une description.

Un peu de logique suffit pour corriger la règle : un profil qui ne fait que décrire des disjoncteurs ne peut pas créer des équipements en général, car un disjoncteur *est* un équipement. Si une sous-classe porte la marque, faites comme si la classe la portait aussi. Dans tous les profils de CGMES 3.0, cela ne change que cette seule classe.

::: tip À vous de jouer
Dans la première requête de cette section, remplacez `cim:Breaker` par `cim:PowerTransformer`. Où est passé SSH ? Vous savez maintenant pourquoi il avait besoin de `cim:Equipment`.
:::

*Sources : IEC 61970-600-2 pour les profils ; les vocabulaires CGMES 3.0.*

Suite : [Lire l’étiquette : l’en-tête du modèle](./model-header)
