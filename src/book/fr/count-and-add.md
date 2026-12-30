---
original: "7cae327d81e2"
---

# Compter et additionner

Une liste de 439 disjoncteurs répond à peu de questions. « Combien sont ouverts ? » et « Quelle puissance chaque ville soutire-t-elle ? » sont de meilleures questions. Pour y répondre, une requête doit ranger les lignes dans des groupes.

## Une ligne pour chaque groupe {#one-row-for-each-group}

Chaque disjoncteur a une position dans SSH. Comptons ceux qui sont ouverts et ceux qui sont fermés :

<cim-example src="breaker-states.rq"></cim-example>

Lisez de l’intérieur vers l’extérieur :

1. Le motif trouve 439 lignes, une pour chaque disjoncteur.
2. `BIND` calcule une nouvelle valeur pour chaque ligne et lui donne un nom. Ici, `IF` transforme `true` ou `false` en un mot.
3. `GROUP BY ?position` réunit les lignes qui ont le même mot.
4. `COUNT(?breaker)` compte les lignes de chaque groupe.

Après `GROUP BY`, il ne reste que les groupes. `SELECT` peut donc montrer ce qui sert à grouper, et des résultats calculés à partir du groupe. Un disjoncteur isolé n’est plus visible.

::: tip À vous de jouer
Ajoutez `?breaker` à la ligne `SELECT`. La requête s’arrête avec une erreur, car le groupe « closed » (fermé) contient 375 disjoncteurs. Lequel voudriez-vous voir ?
:::

À côté de `COUNT`, il y a `SUM`, `AVG`, `MIN` et `MAX`. Tous fonctionnent de la même façon.

## Additionner les mégawatts {#add-the-megawatts}

La puissance d’une charge est dans SSH, et le chemin vers son poste est dans EQ. Quels postes soutirent plus de 500 MW ?

<cim-example src="load-per-substation.rq"></cim-example>

Hällan consomme autant qu’une grande ville. Le reste de la liste est beaucoup plus petit.

Deux choses sont nouvelles ici :

- **`HAVING`** est un filtre pour les groupes. `FILTER` regarde une seule ligne avant l’addition, il ne peut donc pas connaître la somme. `HAVING` regarde le groupe après coup.
- **`SUM(?p)`** additionne les nombres de chaque groupe. Cela fonctionne parce que les valeurs de nos données sont des nombres, et non du texte. Les derniers chiffres peuvent être différents dans un autre outil. [Les nombres qui mentent](./numbers#never-ask-floats-for-equality) vous dit pourquoi.

La requête regroupe par `?s`, le poste lui-même, et aussi par son nom. Si deux postes portaient le même nom, un regroupement par le nom seul additionnerait leurs charges. Ce n’est pas un problème théorique, comme vous le verrez à la [page suivante](./identity).

::: tip À vous de jouer
Remplacez la ligne avec `HAVING` par `FILTER (?p > 100)`, mais placez ce filtre avant la dernière accolade. Vous obtenez maintenant 19 postes. Pour Stupet, la requête n’additionne que la plus grande des deux charges. La question n’est plus la même, et aucune erreur ne vous le dit.
:::

## Compter ce qu’il faut {#count-the-right-thing}

Une somme n’est juste que si chaque chose y figure une seule fois. Imaginez que vous vouliez additionner la charge, et que vous demandiez aussi les disjoncteurs du même poste. Chaque charge reçoit alors une ligne *pour chaque disjoncteur*, et la somme explose.

Regardez donc les lignes avant de les additionner. Supprimez `GROUP BY` et la somme, et lisez les dix premières lignes. Un objet apparaît-il deux fois ? Alors la requête demande trop de choses à la fois.

Suite : [Qui êtes-vous ? L’identité dans CIM](./identity)
