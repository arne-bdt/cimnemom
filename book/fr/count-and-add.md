---
original: "bd47fe8c70f9"
---

# Compter et additionner

Une liste de 439 disjoncteurs ne vous apprend pas grand-chose. « Combien sont ouverts ? » ou « Quelle puissance chaque ville soutire-t-elle ? » sont des questions plus utiles. Pour y répondre, une requête doit ranger les lignes dans des groupes.

## Une ligne par groupe {#one-row-for-each-group}

Chaque disjoncteur a une position dans SSH. Comptons ceux qui sont ouverts et ceux qui sont fermés :

<cim-example src="breaker-states.rq"></cim-example>

Lisez la requête de l’intérieur vers l’extérieur :

1. Le motif trouve 439 lignes, une par disjoncteur.
2. `BIND` calcule une nouvelle valeur pour chaque ligne et lui donne un nom. Ici, `IF` traduit `true` et `false` par un mot.
3. `GROUP BY ?position` réunit les lignes qui ont le même mot.
4. `COUNT(?breaker)` compte les lignes de chaque groupe.

Après `GROUP BY`, il ne reste que les groupes. `SELECT` ne peut donc montrer que le critère de regroupement et des résultats calculés sur le groupe. Les disjoncteurs, pris un par un, ne sont plus visibles.

::: tip À vous de jouer
Ajoutez `?breaker` à la ligne `SELECT`. La requête s’arrête sur une erreur, car le groupe « closed » (fermé) contient 375 disjoncteurs. Lequel faudrait-il afficher ?
:::

En plus de `COUNT`, il y a `SUM`, `AVG`, `MIN` et `MAX`, qui fonctionnent tous de la même façon.

## Additionner les mégawatts {#add-the-megawatts}

La puissance d’une charge est dans SSH, et le chemin vers son poste est dans EQ. Quels postes soutirent plus de 500 MW ?

<cim-example src="load-per-substation.rq"></cim-example>

Hällan consomme autant qu’une grande ville. Les autres postes de la liste sont loin derrière.

Il y a deux nouveautés ici :

- **`HAVING`** est un filtre pour les groupes. `FILTER` examine chaque ligne avant l’addition, il ne peut donc pas connaître la somme. `HAVING` examine le groupe une fois l’addition faite.
- **`SUM(?p)`** additionne les nombres de chaque groupe. Cela fonctionne parce que les valeurs de nos données sont des nombres, et non du texte. Les derniers chiffres peuvent varier d’un outil à l’autre. La page [Les nombres qui mentent](./numbers#never-ask-floats-for-equality) explique pourquoi.

La requête regroupe par `?s`, le poste lui-même, et aussi par son nom. Si deux postes portaient le même nom, un regroupement par le nom seul additionnerait leurs charges. Le risque est bien réel, comme vous le verrez à la [page suivante](./identity).

::: tip À vous de jouer
Supprimez la ligne `HAVING`, et ajoutez `FILTER (?p > 100)` juste avant la dernière accolade. Vous obtenez maintenant 19 postes. Pour Stupet, la requête ne compte plus que la plus grande des deux charges. La question a changé, et aucune erreur ne vous le signale.
:::

## Compter ce qu’il faut {#count-the-right-thing}

Une somme n’est juste que si chaque chose y figure une seule fois. Imaginez que vous additionniez les charges, tout en demandant aussi les disjoncteurs du même poste. Chaque charge apparaît alors une fois *par disjoncteur*, et la somme explose.

Regardez donc les lignes avant de les additionner. Supprimez `GROUP BY` et la somme, et lisez les dix premières lignes. Un objet apparaît deux fois ? C’est que la requête demande trop de choses à la fois.

Suite : [Qui êtes-vous ? L’identité dans CIM](./identity)
