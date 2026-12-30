---
original: "68145c68ea13"
---

# Deux personnes, un réseau

Ada prépare des travaux de maintenance à Hammarvattnet. Ben aussi. Tous deux prennent le même modèle lundi matin, et tous deux renvoient un modèle modifié vendredi. Quel fichier prenez-vous ?

Si vous prenez le plus récent, le travail de l’autre personne disparaît. Personne n’est averti.

Le remède consiste à garder l’état de lundi. Avec trois versions, vous voyez qui a fait quoi :

<cim-example src="who-changed-what.rq"></cim-example>

Sans l’ancien état, vous voyez seulement que les deux fichiers sont différents. Vous ne pouvez pas distinguer une modification d’Ada d’une modification que Ben n’a *pas* faite.

## Réunir les modifications {#put-the-changes-together}

Cela s’appelle une fusion à 3 points (three-way merge). La recette a deux parties : garder ce que personne n’a supprimé, et ajouter ce que quelqu’un a ajouté.

<cim-example src="merge-plans.rq"></cim-example>

Regardez la charge, `ST3_T1_LAST`. Ada et Ben ont eu la même idée, 0,9 MW, elle n’y figure donc qu’une fois. Ce n’est pas un conflit.

Regardez maintenant l’alternateur. Il a deux valeurs. Ada veut 2,5 MW et Ben veut 3,5 MW, et aucun ordinateur ne peut savoir qui a raison. **Un bon outil s’arrête ici et demande à une personne.** Un mauvais outil prend l’une des deux valeurs et ne dit rien.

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

Cela fonctionne parce que chaque propriété a ici une seule valeur. Une propriété à plusieurs valeurs demande une comparaison des ensembles complets. La requête manque aussi un autre conflit : Ada modifie une valeur, et Ben la supprime. Il n’y a alors pas de `?ben` à comparer.
:::

## Pas de conflit, et pourtant plus de courant {#no-conflict-and-still-dark}

Regardez encore une fois le résultat fusionné, et le poste :

<HammarvattnetDiagram />

Ada a ouvert le disjoncteur de la première ligne, `FS50-ST3_L1-S`. Ben a ouvert le disjoncteur de la seconde, `FS50-ST3_L2-S`. Ils ont modifié des objets différents, il n’y a donc aucun conflit.

Et Hammarvattnet est coupé du réseau. Son petit alternateur se retrouve isolé avec une seule charge.

Une fusion compare des déclarations. Elle ne sait pas ce qu’est un réseau. La même règle s’applique donc que pour les [modèles de différence](./differences) : contrôlez le *résultat*. Lancez vos [règles](./validity), puis un calcul de répartition, sur le modèle fusionné. Deux plans corrects peuvent en donner un incorrect.

## Au quotidien {#do-it-every-day}

Gérer des modèles de réseau, c’est surtout cela, répété pendant des années avec beaucoup de monde. Quelques habitudes rendent la chose supportable :

- Donnez à chaque personne ou à chaque projet une copie privée pour travailler. Les informaticiens appellent cela une **branche** (branch).
- N’écrasez jamais une version. Ajoutez-en une nouvelle, et notez qui, quand et pourquoi.
- Donnez un nom à chaque version que vous avez transmise à l’extérieur. Quand quelqu’un vous en parlera l’année prochaine, vous pourrez encore l’ouvrir.
- Fusionnez tôt. Les conflits grandissent avec le temps.

[cimnemom](./own-data#with-cimnemom), le serveur qui accompagne ce livre, fait ces choses pour les modèles CIM. Les requêtes de cette page montrent l’idée qui est derrière.

*Source : ENTSO-E CIM-based Network Model Management Implementation Guide, version 1.0, sur les versions et les lots de modifications. Ada, Ben et leurs plans sont inventés. Ils ne font pas partie des données d’ENTSO-E.*

Suite : [Contrôler les disjoncteurs](./validate-the-breakers)
