---
original: "f0fc145e98c6"
---

# Deux personnes, un réseau

Ada prépare des travaux de maintenance à Hammarvattnet. Ben aussi. Lundi matin, tous deux partent du même modèle. Vendredi, chacun renvoie sa version modifiée. Laquelle prenez-vous ?

Si vous prenez la plus récente, le travail de l’autre disparaît, et personne n’en est averti.

Le remède consiste à garder l’état de lundi. Avec trois versions, vous voyez qui a fait quoi :

<cim-example src="who-changed-what.rq"></cim-example>

Sans l’ancien état, vous voyez seulement que les deux fichiers sont différents. Ada a-t-elle modifié cette valeur, ou est-ce Ben ? Impossible à dire.

## Réunir les modifications {#put-the-changes-together}

Cela s’appelle une fusion à 3 points (three-way merge). La recette tient en deux gestes : garder ce que personne n’a supprimé, et ajouter ce que quelqu’un a ajouté.

<cim-example src="merge-plans.rq"></cim-example>

Regardez la charge, `ST3_T1_LAST`. Ada et Ben ont eu la même idée, 0,9 MW, et cette valeur ne figure donc qu’une fois. Ce n’est pas un conflit.

Regardez maintenant l’alternateur. Il a deux valeurs. Ada veut 2,5 MW et Ben veut 3,5 MW, et aucun ordinateur ne peut savoir qui a raison. **Un bon outil s’arrête ici et pose la question à un humain.** Un mauvais outil choisit l’une des deux valeurs et se tait.

::: tip À vous de jouer
Modifiez la première requête pour qu’elle ne montre que les conflits : le même objet et la même propriété, modifiés par les deux, avec des résultats différents. Il vous faut l’ancien état et les deux plans dans un seul motif.
:::

::: details Afficher une solution
```sparql
PREFIX cgmes: <cgmes:>
PREFIX cim: <http://iec.ch/TC57/CIM100#>

SELECT ?name ?property ?ada ?ben
WHERE {
  GRAPH cgmes:model:SSH { ?object ?property ?before }
  GRAPH cgmes:model:SSH:Ada { ?object ?property ?ada }
  GRAPH cgmes:model:SSH:Ben { ?object ?property ?ben }
  FILTER (?ada != ?before && ?ben != ?before && ?ada != ?ben)
  GRAPH cgmes:model:EQ { ?object cim:IdentifiedObject.name ?name }
}
```

Cela fonctionne parce que chaque propriété a ici une seule valeur. Une propriété à plusieurs valeurs demande une comparaison des ensembles complets. La requête laisse aussi passer un autre conflit : celui où Ada modifie une valeur et où Ben la supprime. Il n’y a alors pas de `?ben` à comparer.
:::

## Aucun conflit, et pourtant c’est la panne {#no-conflict-and-still-dark}

Regardez encore une fois le résultat fusionné, et le poste :

<HammarvattnetDiagram />

Ada a ouvert le disjoncteur de la première ligne, `FS50-ST3_L1-S`. Ben a ouvert le disjoncteur de la seconde, `FS50-ST3_L2-S`. Ils ont modifié des objets différents : il n’y a donc pas le moindre conflit.

Résultat : Hammarvattnet est coupé du réseau, et son petit alternateur se retrouve seul avec une charge.

Une fusion compare des triplets. Elle ne sait pas ce qu’est un réseau. La règle est donc la même que pour les [modèles de différence](./differences) : contrôlez le *résultat*. Lancez vos [règles](./validity), puis un calcul de répartition, sur le modèle fusionné. Deux plans corrects, mis ensemble, peuvent en donner un mauvais.

## Au quotidien {#do-it-every-day}

Gérer des modèles de réseau, c’est surtout cela, année après année, et avec beaucoup plus de deux personnes. Quelques habitudes rendent la chose supportable :

- Donnez à chaque personne ou à chaque projet une copie privée pour travailler. Les informaticiens appellent cela une **branche** (branch).
- N’écrasez jamais une version. Ajoutez-en une nouvelle, et notez qui, quand et pourquoi.
- Donnez un nom à chaque version que vous avez transmise à l’extérieur. Quand quelqu’un vous en parlera l’année prochaine, vous pourrez encore l’ouvrir.
- Fusionnez tôt. Les conflits grandissent avec le temps.

[cimnemom](./own-data#with-cimnemom), le serveur qui accompagne ce livre, fait tout cela pour les modèles CIM. Les requêtes de cette page en montrent le principe.

*Source : ENTSO-E CIM-based Network Model Management Implementation Guide, version 1.0, sur les versions et les lots de modifications. Ada, Ben et leurs plans sont inventés. Ils ne font pas partie des données d’ENTSO-E.*

Suite : [Contrôler les disjoncteurs](./validate-the-breakers)
