---
original: "22d383a379eb"
---

# Objets, classes et associations

Ouvrez la porte de Hammarvattnet et regardez autour de vous. Qu’y a-t-il à l’intérieur ?

<cim-example src="hammarvattnet-equipment.rq"></cim-example>

Chaque ligne du tableau est un **objet** : une chose qui a une identité. La deuxième colonne indique sa **classe**, c’est-à-dire la sorte de chose dont il s’agit. La classe détermine ce que l’on peut dire de l’objet. Un disjoncteur peut être ouvert. Un jeu de barres ne le peut pas.

`cim:` devant une classe signifie que le mot vient de CIM. Vous pouvez lire `cim:ConformLoad` comme « une charge, au sens de CIM ». « Conform » veut dire qu’elle suit la courbe de charge journalière de sa région.

## Trois choses à dire d’un objet {#three-things-to-say-about-an-object}

- Sa **classe** : c’est un `cim:Breaker`, un disjoncteur.
- Ses **attributs** : des valeurs simples, comme le nom « FS50-ST3_L1-S ».
- Ses **associations** : des liens vers d’autres objets, comme le niveau de tension dans lequel il se trouve.

Les noms des attributs et des associations ont deux parties, séparées par un point. `cim:Switch.open` est l’attribut `open` de la classe `Switch`. `cim:Equipment.EquipmentContainer` est l’association qui va d’un équipement à son conteneur.

## Des boîtes dans des boîtes {#boxes-in-boxes}

Les conteneurs mettent de l’ordre dans un modèle. La plus grande boîte est en haut :

| Niveau | Classe | Ici |
|---|---|---|
| Région | `cim:GeographicalRegion` | Svedala |
| Sous-région | `cim:SubGeographicalRegion` | ZON_TYPNÄT_50 |
| Poste | `cim:Substation` | HAMMARVATTNET ST3 |
| Niveau de tension | `cim:VoltageLevel` | HAMMARVATT_5_ST3 |
| Équipement | `cim:Breaker` et d’autres | FS50-ST3_L1-S |

La plus grande boîte est-elle un pays ? Pas exactement. Elle représente le réseau d’**un seul gestionnaire**, et chaque gestionnaire en envoie exactement une. Si plusieurs gestionnaires se partagent un pays, chacun a sa propre région. Ces régions peuvent porter le même nom, mais jamais le même identifiant.

En général, c’est le gestionnaire qui décide comment il divise sa région en sous-régions. Il y a des exceptions : une liaison à courant continu vers un autre réseau reçoit sa propre sous-région. C’est aussi le cas de chaque partie du réseau qui n’est pas synchrone avec le reste, car la fusion des modèles doit pouvoir les distinguer.

Vous ne trouverez pas la boîte du haut dans le fichier d’équipement de Svedala. Les sous-régions ne font que la désigner. Tous les gestionnaires doivent être d’accord sur ces régions. Elles se trouvent donc dans un fichier à part, avec les [données communes](./boundaries).

Regardez encore une fois le résultat de la requête. Il manque une chose que montre le schéma : le transformateur. Il relie deux niveaux de tension, il ne peut donc pas se trouver dans l’un des deux. Il est placé directement dans le poste. Les lignes ont un problème semblable. Elles relient deux postes, et elles ont donc leur propre conteneur, un `cim:Line`.

Les boîtes vous disent où une chose *se trouve*. Elles ne vous disent pas à quoi elle est *raccordée*. C’est une autre question, et elle a [sa propre page](./terminals).

## Combien de sortes de choses y a-t-il ? {#how-many-kinds-of-things-are-there}

<cim-example src="svedala-classes.rq"></cim-example>

38 classes suffisent pour l’équipement de tout un réseau de transport. CIM en connaît beaucoup plus, mais personne ne les utilise toutes.

Le gagnant n’est ni le disjoncteur ni la ligne. C’est `cim:Terminal`, avec 3 536 objets. Il doit être important, et nous n’en avons même pas encore parlé.

::: tip À vous de jouer
Dans la première requête, remplacez `"HAMMARVATTNET ST3"` par `"STORFORS AT131"`. Combien de jeux de barres ce poste a-t-il ?
:::

*Sources : IEC 61970-301 pour les classes ; les descriptions des vocabulaires CGMES 3.0. Pour les régions : la règle CGMES 3.0 C:600:EQ:GeographicalRegion:EQ__4 ; ENTSO-E Quality of CGMES Datasets and Calculations, version 4.1.4 ; ENTSO-E Boundary and Common Data Exchange Specification, version 1.0.0.*

Suite : [Bornes et nœuds](./terminals)
