---
original: "765407553b05"
---

# La frontière entre deux réseaux

Une ligne d’interconnexion commence à Svedala et finit à Belgovia. À qui appartient le point au milieu ? Si chaque côté invente son propre point, la ligne a un trou que personne ne voit. Si un côté décide seul, l’autre doit suivre chaque modification.

La réponse de CGMES est un petit modèle supplémentaire, la **frontière** (boundary). Les deux côtés se mettent d’accord sur ce modèle, et les deux côtés y font référence.

```
Svedala                 frontière               Belgovia
ligne ── borne ──►     nœud commun     ◄── borne ── ligne
```

## Que contient-elle ? {#what-is-in-it}

Très peu de choses, et c’est voulu. Svedala a deux modèles de frontière, un pour chaque voisin :

<cim-example src="boundary-points.rq"></cim-example>

Trois classes font le travail :

- `cim:ConnectivityNode` est le point électrique. Les lignes des deux côtés s’y raccordent.
- `nc:BoundaryPoint` dit que ce nœud est particulier. Il nomme le lieu de chaque côté.
- `nc:BoundaryPointBorder` regroupe les points et nomme les deux parties.

## Comment reconnaît-on un modèle de frontière ? {#how-do-you-recognise-a-boundary}

Pendant longtemps, c’était facile. Un modèle de frontière avait son propre profil. Regardez maintenant les en-têtes de ces deux fichiers :

<cim-example src="boundary-headers.rq"></cim-example>

Le mot-clé `BD` vous dit que c’est un modèle de frontière. Aucun profil ne vous le dit, car les règles ont changé avec le temps :

| Version | Profil d’un modèle de frontière | Mot-clé du profil |
|---|---|---|
| CGMES 2.4.15 | Equipment Boundary et Topology Boundary | EQBD et TPBD |
| CGMES 3.0, première édition | Equipment Boundary | EQBD |
| CGMES 3.0 avec la spécification des frontières de 2024 | Core Equipment, le même profil que pour un réseau. Equipment Boundary ne sert plus que pour la transition. | EQ |

Le profil répond donc à la question « quels mots sont dans le fichier ? » et non plus à « à quoi sert le fichier ? ». C’est le mot-clé dans l’en-tête plus récent qui répond à la deuxième question. ENTSO-E donne exactement cet exemple : un modèle de frontière et un réseau peuvent utiliser le même profil, et des mots-clés différents les distinguent. Un ancien en-tête n’a pas de tel mot-clé. Vous devez alors le savoir par un autre moyen.

::: warning Le contenu n’est pas une preuve
Un modèle de réseau peut répéter les points frontières qu’il utilise. « Il contient des points frontières » ne veut donc pas dire « c’est un modèle de frontière ».
:::

Ce livre donne aux frontières leurs propres noms de graphes. Aucune requête ne les confond ainsi avec un réseau, quel que soit le profil que le fichier indique :

| Graphe | Contenu |
|---|---|
| `cgmes:model:EQ` | L’équipement du réseau Svedala |
| `cgmes:boundary:EQ` | Tous les modèles de frontière de Svedala ensemble |
| `cgmes:boundary-header:EQ` | Leurs en-têtes |

Svedala a deux fichiers de frontière, mais les requêtes voient un seul graphe. La même requête fonctionne donc pour un réseau avec un voisin et pour un réseau avec dix voisins. La classe `nc:BoundaryPointBorder` vous dit toujours quel point appartient à quelle frontière.

::: tip Cherchez la classe, pas le nom
Les modèles de frontière plus anciens marquent leurs points avec `eu:BoundaryPoint`. Les plus récents utilisent `nc:BoundaryPoint`, d’un autre espace de noms. Si votre requête ne trouve aucun point frontière, regardez d’abord le préfixe.
:::

## Un modèle avec des trous {#a-model-with-holes}

La colonne `needs` (a besoin de) des en-têtes montre un fichier de plus : les **données communes** (common data). Il contient des choses qui appartiennent à tout le monde, par exemple les tensions normalisées et les régions. Toutes les parties se mettent d’accord sur ces données, et personne ne les modifie seul.

Les données communes ont le même problème qu’une frontière. Leur fichier utilise le profil Core Equipment, il ressemble donc à un réseau. Dans ce livre, elles sont dans les graphes `cgmes:common:EQ` et `cgmes:common-header:EQ`.

::: warning Les modèles de frontière plus anciens contiennent les données communes
Le fichier séparé est une règle de la nouvelle spécification d’ENTSO-E, et il fonctionne avec CGMES 3.0. Dans des données plus anciennes, les tensions normalisées et les régions sont à l’intérieur du modèle de frontière. Si `cgmes:common:EQ` est vide, cherchez-les dans `cgmes:boundary:EQ`.
:::

Dans les fichiers plus récents, les données communes ne doivent pas se trouver dans le modèle de frontière. Sinon, chaque frontière a sa propre idée du 380 kV.

L’équipement de Svedala n’est donc pas complet sans les autres fichiers. Combien de fois y fait-il référence ?

<cim-example src="boundary-references.rq"></cim-example>

Regardez d’abord les frontières. Svedala a sept lignes d’interconnexion. Au bout de chacune, il y a aussi une injection qui remplace le voisin. Cela fait 14 équipements, et tous utilisent un nœud et un conteneur d’un modèle de frontière.

Sans le modèle de frontière, ces 14 bornes ne mènent nulle part. Sans les données communes, aucune ligne ne connaît sa tension. **Chargez d’abord les modèles de frontière et les données communes, et ne jugez le modèle qu’ensuite.**

## Tout le monde est-il là ? {#does-everybody-show-up}

Ajoutons maintenant le réseau de Belgovia. Pour chaque point frontière, qui y a une ligne ?

<cim-example src="boundary-sides.rq"></cim-example>

- Les trois points `Bouchala` ne posent pas de problème. Une ligne arrive de chaque côté.
- Les quatre points `Parila` n’ont une ligne que du côté de Svedala. C’est la frontière avec Espheim, et personne ne nous a donné le modèle d’Espheim. Dans un processus réel, vous le réclamez maintenant.
- `Madgar4-Leyva1` n’a aucune ligne. La frontière connaît un point qu’aucun des deux modèles n’utilise.

Chaque fichier, pris seul, est correct. Seul un contrôle sur l’ensemble des modèles trouve les trous.

::: tip À vous de jouer
Supprimez le mot `OPTIONAL` avec ses accolades et gardez les lignes qui sont à l’intérieur. Combien de lignes reste-t-il ? Et pourquoi cette version de la requête est-elle dangereuse ?
:::

## Une ligne, deux moitiés {#one-line-two-halves}

Chaque côté décrit sa propre moitié d’une ligne d’interconnexion. La ligne complète n’existe dans aucun fichier. Vous ne l’obtenez que par le nœud commun :

<cim-example src="tie-lines.rq"></cim-example>

Les deux moitiés sont en série, les réactances s’additionnent donc. La variable `?voltage` figure dans les deux réseaux et dans les données communes. Une ligne du tableau n’apparaît que si les deux côtés utilisent la même tension normalisée. Cela fonctionne parce qu’aucun côté n’a sa propre copie de « 380 kV ».

::: tip À vous de jouer
Divisez `?x1` par `?km1`, et `?x2` par `?km2`. Pour quelle ligne les deux moitiés ont-elles la même valeur par kilomètre ?
:::

## Bon à savoir {#good-to-know}

- **L’identifiant du nœud est une promesse.** S’il change, tous les réseaux à cette frontière doivent changer aussi. Mettez-vous d’abord d’accord sur une nouvelle version du modèle de frontière.
- **Un fichier par frontière**, c’est pratique. Une modification entre Svedala et Espheim ne touche alors pas Belgovia.
- **Une copie peut être correcte.** Si la frontière passe à l’intérieur d’un poste, les deux réseaux peuvent répéter les objets partagés de la frontière. Ils doivent garder les mêmes identifiants. Le programme qui fusionne les réseaux doit les reconnaître. C’est aussi vrai pour les données communes, et là, c’est toujours le fichier commun qui a raison.
- **Les frontières ont aussi des erreurs.** Quand vous connaîtrez SHACL, nous [contrôlerons la frontière](./validity#the-border-needs-a-check-too) et nous en trouverons une.

*Sources : ENTSO-E Boundary and Common Data Exchange Specification, version 1.0.0 ; ENTSO-E Metadata for Dataset and Distribution Specification, version 2.4.0 ; les vocabulaires CGMES 3.0.*

Suite : [Les voisins : assembler plusieurs réseaux](./assembly)
