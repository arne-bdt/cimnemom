---
original: "4033d24048c2"
---

# La frontière entre deux réseaux

Une ligne d’interconnexion commence à Svedala et finit à Belgovia. À qui appartient le point au milieu ? Si chaque côté invente son propre point, la ligne a un trou que personne ne voit. Si un côté décide seul, l’autre doit suivre chaque modification.

CGMES répond par un petit modèle supplémentaire, la **frontière** (boundary). Les deux côtés se mettent d’accord sur son contenu, et tous deux y font référence.

```
Svedala                 frontière               Belgovia
ligne ── borne ──►     nœud commun     ◄── borne ── ligne
```

## Que contient une frontière ? {#what-is-in-it}

Très peu de choses, et c’est voulu. Svedala a deux modèles de frontière, un pour chaque voisin :

<cim-example src="boundary-points.rq"></cim-example>

Trois classes suffisent :

- `cim:ConnectivityNode` est le point électrique. Les lignes des deux côtés s’y raccordent.
- `nc:BoundaryPoint` signale que ce nœud est particulier, et indique le lieu de chaque côté.
- `nc:BoundaryPointBorder` regroupe les points et dit qui sont les deux parties.

## Comment reconnaît-on un modèle de frontière ? {#how-do-you-recognise-a-boundary}

Pendant longtemps, c’était facile. Un modèle de frontière avait son propre profil. Regardez maintenant les en-têtes de ces deux fichiers :

<cim-example src="boundary-headers.rq"></cim-example>

Le mot-clé `BD` vous dit que c’est un modèle de frontière. Ne vous fiez pas au profil pour cela, car les règles ont changé avec le temps :

| Version | Profil d’un modèle de frontière | Mot-clé du profil |
|---|---|---|
| CGMES 2.4.15 | Equipment Boundary et Topology Boundary | EQBD et TPBD |
| CGMES 3.0, première édition | Equipment Boundary | EQBD |
| CGMES 3.0 avec la spécification des frontières de 2024 | Core Equipment, le même profil que pour un réseau. Equipment Boundary ne sert plus que pour la transition. | EQ |

Le profil répond donc à la question « quels mots sont dans le fichier ? » et non plus à « à quoi sert le fichier ? ». C’est désormais le mot-clé de l’en-tête, dans sa nouvelle forme, qui répond à la seconde. ENTSO-E donne exactement cet exemple : un modèle de frontière et un réseau peuvent utiliser le même profil, et des mots-clés différents les distinguent. Dans un ancien en-tête, ce mot-clé n’existe pas. À vous, alors, de trouver l’information ailleurs.

::: warning Le contenu n’est pas une preuve
Un modèle de réseau peut répéter les points frontières qu’il utilise. « Il contient des points frontières » ne veut donc pas dire « c’est un modèle de frontière ».
:::

Dans ce livre, les frontières ont donc leurs propres noms de graphes. Ainsi, aucune requête ne les confond avec un réseau, quel que soit le profil indiqué dans le fichier :

| Graphe | Contenu |
|---|---|
| `cgmes:model:EQ` | L’équipement du réseau Svedala |
| `cgmes:boundary:EQ` | Tous les modèles de frontière de Svedala ensemble |
| `cgmes:boundary-header:EQ` | Leurs en-têtes |

Svedala a deux fichiers de frontière, mais les requêtes ne voient qu’un seul graphe. La même requête fonctionne donc, que le réseau ait un voisin ou dix. La classe `nc:BoundaryPointBorder` vous dit toujours quel point appartient à quelle frontière.

::: tip Cherchez la classe, pas le nom
Les modèles de frontière plus anciens marquent leurs points avec `eu:BoundaryPoint`. Les plus récents utilisent `nc:BoundaryPoint`, d’un autre espace de noms. Si votre requête ne trouve aucun point frontière, regardez d’abord le préfixe.
:::

## Un modèle avec des trous {#a-model-with-holes}

Dans le tableau des en-têtes, plus haut, la colonne `needs` (« a besoin de ») révèle un fichier de plus : les **données communes** (common data). Il contient ce qui appartient à tout le monde, par exemple les tensions normalisées et les régions. Toutes les parties se mettent d’accord sur ces données, et personne ne les modifie seul.

Les données communes posent le même problème qu’une frontière : comme leur fichier utilise le profil Core Equipment, il ressemble à un réseau. Dans ce livre, elles sont dans les graphes `cgmes:common:EQ` et `cgmes:common-header:EQ`.

::: warning Les modèles de frontière plus anciens contiennent les données communes
Le fichier séparé est une règle de la nouvelle spécification d’ENTSO-E, et il fonctionne avec CGMES 3.0. Dans des données plus anciennes, les tensions normalisées et les régions sont à l’intérieur du modèle de frontière. Si `cgmes:common:EQ` est vide, cherchez-les dans `cgmes:boundary:EQ`.
:::

Dans les fichiers plus récents, les données communes ne doivent pas se trouver dans le modèle de frontière. Sinon, chaque frontière aurait sa propre idée du 380 kV.

L’équipement de Svedala n’est donc pas complet sans les autres fichiers. Combien de fois y fait-il référence ?

<cim-example src="boundary-references.rq"></cim-example>

Regardez d’abord les frontières. Svedala a sept lignes d’interconnexion. Au bout de chacune, il y a aussi une injection qui remplace le voisin. Cela fait 14 équipements, et tous utilisent un nœud et un conteneur d’un modèle de frontière.

Sans le modèle de frontière, ces 14 bornes ne mènent nulle part. Sans les données communes, aucune ligne ne connaît sa tension. **Chargez d’abord les modèles de frontière et les données communes, et ne jugez le modèle qu’ensuite.**

## Tout le monde est-il là ? {#does-everybody-show-up}

Ajoutons maintenant le réseau de Belgovia. Qui a une ligne à chaque point frontière ?

<cim-example src="boundary-sides.rq"></cim-example>

- Les trois points `Bouchala` ne posent pas de problème. Une ligne arrive de chaque côté.
- Les quatre points `Parila` n’ont une ligne que du côté de Svedala. C’est la frontière avec Espheim, et personne ne nous a donné le modèle d’Espheim. En conditions réelles, ce serait le moment de le réclamer.
- `Madgar4-Leyva1` n’a aucune ligne. La frontière connaît un point qu’aucun des deux modèles n’utilise.

Chaque fichier, pris seul, est correct. Seul un contrôle de l’ensemble des modèles révèle les trous.

::: tip À vous de jouer
Supprimez le mot `OPTIONAL` avec ses accolades, mais gardez leur contenu. Combien de lignes reste-t-il dans le résultat ? Et pourquoi cette version de la requête est-elle dangereuse ?
:::

## Une ligne, deux moitiés {#one-line-two-halves}

Chaque côté décrit sa propre moitié d’une ligne d’interconnexion. La ligne complète n’existe dans aucun fichier. Seul le nœud commun permet de la reconstituer :

<cim-example src="tie-lines.rq"></cim-example>

Les deux moitiés sont en série : leurs réactances s’additionnent. La variable `?voltage` figure dans les deux réseaux et dans les données communes. Une ligne du tableau n’apparaît que si les deux côtés utilisent la même tension normalisée. Cela fonctionne parce qu’aucun côté n’a sa propre copie de « 380 kV ».

::: tip À vous de jouer
Divisez `?x1` par `?km1`, et `?x2` par `?km2`. Pour quelle ligne les deux moitiés ont-elles la même valeur par kilomètre ?
:::

## Bon à savoir {#good-to-know}

- **L’identifiant du nœud est une promesse.** S’il change, tous les réseaux à cette frontière doivent changer aussi. Mettez-vous d’abord d’accord sur une nouvelle version du modèle de frontière.
- **La version citée dans un en-tête n’est qu’un indice.** Tout le monde ne passe pas à une nouvelle version le même jour. Pour la fusion, [une seule version officielle](./assembly#the-boundary-is-an-exception) vaut pour tous les modèles, même si un en-tête en cite une plus ancienne.
- **Un fichier par frontière**, c’est pratique. Une modification entre Svedala et Espheim ne touche alors pas Belgovia.
- **Une copie n’est pas forcément une erreur.** Si la frontière passe à l’intérieur d’un poste, les deux réseaux peuvent répéter les objets partagés de la frontière, à condition de garder les mêmes identifiants. Au programme qui fusionne les réseaux de les reconnaître. Il en va de même pour les données communes, sauf que là, c’est toujours le fichier commun qui fait foi.
- **Les frontières contiennent aussi des erreurs.** Quand vous connaîtrez SHACL, nous [contrôlerons la frontière](./validity#the-border-needs-a-check-too) et nous en trouverons une.

*Sources : ENTSO-E Boundary and Common Data Exchange Specification, version 1.0.0 ; ENTSO-E Metadata for Dataset and Distribution Specification, version 2.4.0 ; les vocabulaires CGMES 3.0.*

Suite : [Assembler son réseau avec ceux des voisins](./assembly)
