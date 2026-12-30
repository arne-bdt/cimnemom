---
original: "560d8c85e37b"
---

# Trouver les disjoncteurs

Maintenant, c’est vous qui écrivez les requêtes. Commençons petit : comment s’appellent les disjoncteurs de Svedala ?

<cim-example src="first-query.rq"></cim-example>

Une requête SPARQL est un motif avec des trous. Vous écrivez des triplets, et vous mettez une variable avec un point d’interrogation là où vous ne connaissez pas la réponse.

- `?breaker a cim:Breaker` correspond à chaque chose qui est un disjoncteur. Le petit mot `a` signifie « est un ».
- `?breaker cim:IdentifiedObject.name ?name` correspond à son nom. C’est la même variable, ce doit donc être le même disjoncteur.
- `SELECT` dit quelles variables vous voulez voir. `ORDER BY` trie, et `LIMIT` s’arrête après dix lignes.

::: tip À vous de jouer
Supprimez la ligne avec `LIMIT`. Le livre affiche au maximum 100 lignes, vous ne voyez donc pas les 439 disjoncteurs. Pour les compter, remplacez `SELECT ?name` par `SELECT (COUNT(?name) AS ?n)` et supprimez aussi `ORDER BY ?name`.
:::

## Dans quel poste, et dans quelle position ? {#which-substation-and-is-it-open}

Une liste de noms n’est pas très utile. Prenons nos deux postes préférés et ajoutons la position des disjoncteurs.

<cim-example src="breakers.rq"></cim-example>

Tous les disjoncteurs de Hammarvattnet sont fermés. À Storfors, l’un d’eux est ouvert. [Retenez-le](./switch-state).

Un disjoncteur ne connaît pas son poste. Il ne connaît que le conteneur dans lequel il se trouve, et ce conteneur est un niveau de tension. Le niveau de tension, lui, connaît le poste. La requête franchit les deux étapes en une seule ligne :

```sparql
cim:Equipment.EquipmentContainer/cim:VoltageLevel.Substation ?s
```

Le `/` signifie « puis suivre ». Cela s’appelle un chemin de propriétés (property path).

Le dernier motif regarde dans un deuxième graphe. Le disjoncteur est dans EQ, et sa position est dans SSH. La variable `?b` fait le lien entre les deux.

`VALUES` donne à la requête une liste de départ. C’est aussi pour cela que cette requête est rapide : elle regarde deux postes, et non 56.

Le point-virgule est lui aussi une abréviation. Il signifie « et de plus, le même sujet… ».

## Les postes qui disparaissent {#the-substations-that-disappear}

Combien de disjoncteurs chaque poste a-t-il ?

<cim-example src="breakers-per-substation.rq"></cim-example>

`GROUP BY` fait une ligne pour chaque poste, et `COUNT` compte ses disjoncteurs. La [page suivante](./count-and-add) explique les deux. Ici, regardez les nombres.

Beaucoup de petits postes n’en ont aucun. Vous ne les voyez que grâce au mot `OPTIONAL`. Il signifie : ajouter ceci si possible, mais garder la ligne dans tous les cas.

::: tip À vous de jouer
Supprimez `OPTIONAL` avec ses accolades et gardez les deux lignes qui sont à l’intérieur. Le plus petit nombre de la liste est maintenant 2. Les postes sans disjoncteur ont disparu, et personne ne vous l’a dit.
:::

C’est la surprise la plus fréquente en SPARQL. Un motif sans correspondance n’est pas une erreur. La ligne n’est tout simplement pas là.

Suite : [Compter et additionner](./count-and-add)
