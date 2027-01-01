---
original: "be220f5d0337"
---

# Objets, classes et associations

Poussez la porte de Hammarvattnet et regardez autour de vous. Que voyez-vous ?

<cim-example src="hammarvattnet-equipment.rq"></cim-example>

Chaque ligne du tableau est un **objet** : une chose qui a sa propre identité. La deuxième colonne indique sa **classe**, c’est-à-dire de quel genre de chose il s’agit. De la classe dépend ce que l’on peut dire de l’objet. Un disjoncteur peut être ouvert. Un jeu de barres, non.

Devant une classe, `cim:` signale que le mot vient de CIM. Vous pouvez lire `cim:ConformLoad` comme « une charge, au sens de CIM ». « Conform » veut dire qu’elle suit la courbe de charge journalière de sa région.

## Trois choses à dire d’un objet {#three-things-to-say-about-an-object}

- Sa **classe** : ici `cim:Breaker`, un disjoncteur.
- Ses **attributs** : des valeurs simples, comme le nom « FS50-ST3_L1-S ».
- Ses **associations** : des liens vers d’autres objets, comme le niveau de tension dans lequel il se trouve.

Les noms des attributs et des associations ont deux parties, séparées par un point. `cim:Switch.open` est l’attribut `open` de la classe `Switch`. `cim:Equipment.EquipmentContainer` est l’association qui va d’un équipement à son conteneur.

## Comme des poupées russes {#boxes-in-boxes}

Ce sont les conteneurs qui mettent de l’ordre dans un modèle. Ils s’emboîtent les uns dans les autres, le plus grand en haut du tableau :

| Niveau | Classe | Ici |
|---|---|---|
| Région | `cim:GeographicalRegion` | Svedala |
| Sous-région | `cim:SubGeographicalRegion` | ZON_TYPNÄT_50 |
| Poste | `cim:Substation` | HAMMARVATTNET ST3 |
| Niveau de tension | `cim:VoltageLevel` | HAMMARVATT_5_ST3 |
| Équipement | `cim:Breaker` et d’autres | FS50-ST3_L1-S |

La plus grande poupée, est-ce un pays ? Pas tout à fait. Elle représente le réseau d’**un seul gestionnaire**, et chaque gestionnaire en envoie une, et une seule. Si plusieurs gestionnaires se partagent un pays, chacun a sa propre région. Chaque région doit avoir son propre identifiant, et mieux vaut lui donner aussi son propre nom. Les règles d’ENTSO-E autorisent deux régions du même nom, mais on risque alors de les confondre.

En général, le gestionnaire découpe sa région en sous-régions comme il l’entend. Il y a des exceptions : une liaison à courant continu vers un autre réseau a droit à sa propre sous-région, tout comme chaque partie du réseau qui n’est pas synchrone avec le reste. Il faut en effet pouvoir les distinguer au moment de fusionner les modèles.

Vous ne trouverez pas la plus grande poupée dans le fichier d’équipement de Svedala : les sous-régions ne font qu’y renvoyer. Comme tous les gestionnaires doivent être d’accord sur ces régions, elles se trouvent dans un fichier à part, avec les [données communes](./boundaries).

Revenez au résultat de la requête. Un appareil du schéma n’y figure pas : le transformateur. Comme il relie deux niveaux de tension, il ne peut être rangé ni dans l’un ni dans l’autre. Il est donc placé directement dans le poste. Les lignes posent un problème semblable : elles relient deux postes. Elles ont donc leur propre conteneur, un `cim:Line`.

Les conteneurs vous disent où une chose *se trouve*, mais pas à quoi elle est *raccordée*. C’est une autre question, et elle a [sa propre page](./terminals).

## Combien de sortes d’objets y a-t-il ? {#how-many-kinds-of-things-are-there}

<cim-example src="svedala-classes.rq"></cim-example>

38 classes suffisent pour l’équipement de tout un réseau de transport. CIM en connaît beaucoup plus, mais personne ne les utilise toutes.

Et la grande gagnante n’est ni le disjoncteur ni la ligne. C’est la classe `cim:Terminal`, avec 3 536 objets. Elle doit être importante, et nous n’en avons pas encore dit un mot.

::: tip À vous de jouer
Dans la première requête, remplacez `"HAMMARVATTNET ST3"` par `"STORFORS AT131"`. Combien de jeux de barres ce poste a-t-il ?
:::

*Sources : IEC 61970-301 pour les classes ; les descriptions des vocabulaires CGMES 3.0. Pour les régions : la règle CGMES 3.0 C:600:EQ:GeographicalRegion:EQ__4 ; ENTSO-E Quality of CGMES Datasets and Calculations, version 4.1.4 ; ENTSO-E Boundary and Common Data Exchange Specification, version 1.0.0.*

Suite : [Bornes et nœuds](./terminals)
