---
original: "ce586991c2dc"
---

# Bornes et nœuds

Une ligne ne connaît pas ses voisins. Un disjoncteur ne sait pas quelle ligne il protège. Comment un modèle sait-il alors ce qui est raccordé à quoi ?

Pensez à des fiches et à des multiprises.

- Chaque équipement a des **bornes** (terminals). Ce sont les fiches. Un disjoncteur en a deux, une ligne en a deux, une charge en a une.
- Un **nœud de connectivité** (connectivity node) est la multiprise. Tout ce qui est branché sur le même nœud est relié, sans aucune résistance entre les deux.

Voici le côté 10 kV de notre poste d’attache, avec une ligne du tableau pour chaque fiche :

<cim-example src="hammarvattnet-terminals.rq"></cim-example>

Lisez à partir du bas. Quatre fiches sont dans le nœud ST3_A10_HAMMARVA : le jeu de barres et un côté de trois disjoncteurs. Prenez maintenant un disjoncteur, `FS10-ST3_LAST-S`. Son côté 2 est dans le nœud $BUS_1531, avec la charge ST3_T1_LAST. Le chemin du jeu de barres à la charge est donc :

```
ST3_A10_HAMMARVA ── disjoncteur FS10-ST3_LAST-S ── $BUS_1531 ── charge ST3_T1_LAST
```

Comparez cela avec la moitié droite du [schéma](./meet-svedala#meet-your-home-substation). C’est la même information. Le schéma est pour vous, et le tableau est pour l’ordinateur.

## Pourquoi si compliqué ? {#why-so-complicated}

Un lien direct du disjoncteur à la charge serait plus court. Mais il ne suffit pas :

- Un nœud peut accueillir autant de fiches que l’on veut. Avec des liens directs, dix choses sur un jeu de barres demanderaient 45 liens.
- Un disjoncteur a deux côtés, et il est important de savoir lequel est lequel. Une fiche a un numéro, `cim:ACDCTerminal.sequenceNumber`.
- Les mesures intéressantes appartiennent aux fiches. La puissance n’est pas la même aux deux extrémités d’une ligne, car la ligne en perd une partie en chemin.

Voilà pourquoi la borne est l’objet le plus fréquent du modèle.

## Les flèches partent de la borne {#the-arrows-point-away-from-the-terminal}

La borne connaît son équipement (`cim:Terminal.ConductingEquipment`) et son nœud (`cim:Terminal.ConnectivityNode`). L’équipement et le nœud ne savent rien de la borne. C’est typique de CIM, et cela surprend presque tout le monde. Heureusement, une requête peut suivre une flèche dans les deux sens.

::: tip À vous de jouer
Regardez l’autre côté du transformateur. Remplacez `"HAMMARVATT_G_ST3"` par `"HAMMARVATT_5_ST3"`. Vous trouvez les extrémités de deux lignes. Comment s’appellent-elles ?
:::

*Source : les descriptions des classes dans les vocabulaires CGMES 3.0.*

Suite : [D’un réseau à l’ensemble](./exchange)
