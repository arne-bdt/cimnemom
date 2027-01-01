---
original: "6ed7271746e4"
---

# Bornes et nœuds

Une ligne ne connaît pas ses voisins. Un disjoncteur ne sait pas quelle ligne il protège. Alors, comment un modèle sait-il ce qui est raccordé à quoi ?

Pensez à des fiches et à des multiprises.

- Chaque équipement a des **bornes** (terminals). Ce sont les fiches. Un disjoncteur en a deux, une ligne en a deux, une charge en a une.
- Un **nœud de connectivité** (connectivity node), c’est la multiprise. Tous les équipements branchés sur le même nœud sont reliés entre eux, sans la moindre résistance.

<PlugsAndSockets />

Voici la même partie de notre poste d’attache sous forme de tableau, avec une ligne par fiche :

<cim-example src="hammarvattnet-terminals.rq"></cim-example>

Commencez par le bas. Quatre fiches sont branchées sur le nœud ST3_A10_HAMMARVA : celle du jeu de barres et celles de trois disjoncteurs, chacun par un de ses côtés. Prenez l’un de ces disjoncteurs, `FS10-ST3_LAST-S`. Son côté 2 est branché sur le nœud $BUS_1531, comme la charge ST3_T1_LAST. Pour aller du jeu de barres à la charge, le chemin est donc :

```
ST3_A10_HAMMARVA ── disjoncteur FS10-ST3_LAST-S ── $BUS_1531 ── charge ST3_T1_LAST
```

Comparez avec la moitié droite du [schéma](./meet-svedala#meet-your-home-substation) : l’information est la même. Le schéma est pour vous, le tableau pour l’ordinateur.

## Pourquoi faire si compliqué ? {#why-so-complicated}

Un lien direct du disjoncteur à la charge serait plus court. Mais cela ne suffirait pas :

- Un nœud accueille autant de fiches que l’on veut. Pour relier directement entre eux dix équipements d’un jeu de barres, il faudrait 45 liens.
- Un disjoncteur a deux côtés, et il ne faut pas les confondre. Chaque fiche a donc un numéro, `cim:ACDCTerminal.sequenceNumber`.
- C’est au niveau des fiches que se font les mesures intéressantes. La puissance n’est pas la même aux deux extrémités d’une ligne, car il s’en perd un peu en chemin.

Voilà pourquoi la borne est l’objet le plus fréquent du modèle.

## Les flèches partent de la borne {#the-arrows-point-away-from-the-terminal}

La borne connaît son équipement (`cim:Terminal.ConductingEquipment`) et son nœud (`cim:Terminal.ConnectivityNode`). L’inverse n’est pas vrai : ni l’équipement ni le nœud ne connaissent la borne. C’est typique de CIM, et cela surprend presque tout le monde. Heureusement, une requête peut suivre une flèche dans les deux sens.

::: tip À vous de jouer
Passez de l’autre côté du transformateur : remplacez `"HAMMARVATT_G_ST3"` par `"HAMMARVATT_5_ST3"`. Vous y trouverez les extrémités de deux lignes. Comment s’appellent-elles ?
:::

*Source : les descriptions des classes dans les vocabulaires CGMES 3.0.*

Suite : [D’un seul réseau au modèle commun](./exchange)
