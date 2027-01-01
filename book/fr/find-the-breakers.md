---
original: "e5cea15ff6b3"
---

# Trouver les disjoncteurs

À vous d’écrire des requêtes, maintenant. Commençons modestement : comment s’appellent les disjoncteurs de Svedala ?

<cim-example src="first-query.rq"></cim-example>

Une requête SPARQL, c’est un texte à trous. Vous écrivez des triplets et, là où vous ne connaissez pas la réponse, vous mettez une variable qui commence par un point d’interrogation. L’ensemble s’appelle un motif.

- `?breaker a cim:Breaker` trouve tout ce qui est un disjoncteur. Le petit mot `a` signifie « est un ».
- `?breaker cim:IdentifiedObject.name ?name` trouve son nom. La variable est la même, il s’agit donc forcément du même disjoncteur.
- `SELECT` indique les variables que vous voulez voir. `ORDER BY` trie les lignes, et `LIMIT` s’arrête à la dixième.

::: tip À vous de jouer
Supprimez la ligne `LIMIT`. Comme le livre affiche au maximum 100 lignes, vous ne verrez toujours pas les 439 disjoncteurs. Pour les compter, remplacez `SELECT ?name` par `SELECT (COUNT(?name) AS ?n)` et supprimez aussi `ORDER BY ?name`.
:::

## Dans quel poste, et dans quelle position ? {#which-substation-and-is-it-open}

Une liste de noms ne sert pas à grand-chose. Prenons les deux postes mis en évidence sur la carte, Hammarvattnet et Storfors, et ajoutons la position de leurs disjoncteurs.

<cim-example src="breakers.rq"></cim-example>

À Hammarvattnet, tous les disjoncteurs sont fermés. À Storfors, l’un d’eux est ouvert. Gardez-le en tête, [nous y reviendrons](./switch-state).

Un disjoncteur ne connaît pas son poste. Il ne connaît que son conteneur, et ce conteneur est un niveau de tension. C’est le niveau de tension qui connaît le poste. La requête franchit les deux étapes en une seule ligne :

```sparql
cim:Equipment.EquipmentContainer/cim:VoltageLevel.Substation ?s
```

Le `/` signifie « et de là, passer à ». C’est ce qu’on appelle un chemin de propriétés (property path).

Le dernier motif va chercher dans un deuxième graphe. Le disjoncteur est dans EQ, mais sa position est dans SSH. La variable `?b` fait le lien entre les deux.

`VALUES` donne à la requête une liste de départ. C’est aussi ce qui la rend rapide : elle n’examine que deux postes, au lieu de 56.

Quant au point-virgule, il vous évite de répéter le sujet. Il signifie « et le même sujet a aussi… ».

## Les postes qui disparaissent {#the-substations-that-disappear}

Combien de disjoncteurs chaque poste a-t-il ?

<cim-example src="breakers-per-substation.rq"></cim-example>

`GROUP BY` produit une ligne par poste, et `COUNT` compte ses disjoncteurs. La [page suivante](./count-and-add) explique les deux. Pour l’instant, regardez les nombres.

Beaucoup de petits postes n’ont aucun disjoncteur. Si vous les voyez quand même, c’est grâce au mot `OPTIONAL`. Il signifie : ajouter ceci si possible, mais garder la ligne dans tous les cas.

::: tip À vous de jouer
Supprimez `OPTIONAL` et ses accolades, mais gardez les deux lignes qu’elles contiennent. Le plus petit nombre de la liste est maintenant 2. Les postes sans disjoncteur ont disparu, et personne ne vous a prévenu.
:::

C’est la surprise la plus fréquente en SPARQL. Un motif qui ne trouve rien ne provoque pas d’erreur. La ligne manque, tout simplement.

Suite : [Compter et additionner](./count-and-add)
